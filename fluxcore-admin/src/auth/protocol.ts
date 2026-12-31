import { opsEnabled, validOps } from "../operations/afterSales";
import { operationsEnabled, operationsPath } from "../operations/model";
import { marketingTarget } from "../marketing/model";
import {
  fulfillmentEnabled,
  saleTarget,
  ordersEnabled,
  paymentsEnabled,
} from "../orders/model";
import { catalogEnabled, validTarget } from "../catalog/routes";
import * as oauth from "oauth4webapi";

import { RequestFailure } from "../api/client";
const issuer = "http://[::1]:18081";
const origin = "http://127.0.0.1:5174";
const callback = origin + "/auth/callback";
const client = {
  client_id: "fluxcore-admin-web",
  id_token_signed_response_alg: "RS256",
  [oauth.clockTolerance]: 30,
};
const loginKey = "admin.login";
export const logoutKey = "admin.logout";
export const targetPath = (path: string) =>
  (opsEnabled && validOps(path)) ||
  (operationsEnabled && path === operationsPath) ||
  marketingTarget(path) ||
  (fulfillmentEnabled &&
    import.meta.env.VITE_AFTER_SALES_LOCAL === "true" &&
    saleTarget(path)) ||
  (fulfillmentEnabled && path === "/trade/fulfillments") ||
  (paymentsEnabled && path === "/trade/payments") ||
  (ordersEnabled && path === "/trade/orders") ||
  path === "/system/staff" ||
  (catalogEnabled && validTarget(path))
    ? path
    : "/";

function save(key: string, data: object) {
  if (location.origin !== origin) throw new Error();
  sessionStorage.setItem(key, JSON.stringify({ ...data, created: Date.now() }));
}

function consume(key: string, params: URLSearchParams) {
  const raw = sessionStorage.getItem(key);
  sessionStorage.removeItem(key);
  const tx = JSON.parse(raw || "null");
  const age = Date.now() - tx?.created;
  if (
    !tx?.state ||
    !(age >= 0 && age < 300000) ||
    params.get("state") !== tx.state ||
    new Set(params.keys()).size !== params.size
  )
    throw new Error();
  return tx;
}

export function clearTransactions() {
  sessionStorage.removeItem(loginKey);
  sessionStorage.removeItem(logoutKey);
}

export async function authorize(path: string, current: () => boolean) {
  const state = oauth.generateRandomState(),
    nonce = oauth.generateRandomNonce(),
    verifier = oauth.generateRandomCodeVerifier();
  const challenge = await oauth.calculatePKCECodeChallenge(verifier);
  if (!current()) return;
  save(loginKey, { state, nonce, verifier, path: targetPath(path) });
  const query = new URLSearchParams({
    state,
    nonce,
    client_id: client.client_id,
    redirect_uri: callback,
    response_type: "code",
    scope: "openid admin.access",
    code_challenge: challenge,
    code_challenge_method: "S256",
  });
  location.assign(issuer + "/oauth2/authorize?" + query);
}

export async function exchange(params: URLSearchParams) {
  const tx = consume(loginKey, params);
  if (
    !tx.nonce ||
    !tx.verifier ||
    !params.get("code") ||
    params.has("error") ||
    [...params.keys()].some((k) => !["code", "state", "iss"].includes(k))
  )
    throw new Error();
  // 仅允许本机 staff-local 的固定发行方通过 HTTP 联调。
  const options = {
    [oauth.allowInsecureRequests]: true,
    signal: AbortSignal.timeout(10000),
    [oauth.customFetch]: async (url: string, init: RequestInit) => {
      if (new URL(url).origin !== issuer) throw new Error();
      const response = await fetch(url, {
        ...init,
        credentials: "omit",
        redirect: "error",
      });
      if (response.status === 503) throw new RequestFailure("unavailable");
      return response;
    },
  };
  const url = new URL(issuer);
  const server = await oauth.processDiscoveryResponse(
    url,
    await oauth.discoveryRequest(url, options),
  );
  if (
    server.token_endpoint !== issuer + "/oauth2/token" ||
    server.jwks_uri !== issuer + "/oauth2/jwks"
  )
    throw new Error();
  const validated = oauth.validateAuthResponse(
    server,
    client,
    params,
    tx.state,
  );
  const response = await oauth.authorizationCodeGrantRequest(
    server,
    client,
    oauth.None(),
    validated,
    callback,
    tx.verifier,
    options,
  );
  const tokens = await oauth.processAuthorizationCodeResponse(
    server,
    client,
    response,
    { expectedNonce: tx.nonce, requireIdToken: true },
  );
  await oauth.validateApplicationLevelSignature(server, response, options);
  const claims = oauth.getValidatedIdTokenClaims(tokens);
  if (
    !claims ||
    !/^staff:[1-9]\d*$/.test(claims.sub) ||
    claims.iat > Date.now() / 1000 + 30 ||
    tokens.token_type !== "bearer" ||
    tokens.refresh_token
  )
    throw new Error();
  return {
    subject: claims.sub,
    token: tokens.access_token,
    path: targetPath(tx.path),
  };
}

export async function endSession(token: string) {
  if (!token || location.origin !== origin) throw new Error();
  const result = await fetch(issuer + "/connect/logout/session", {
    method: "POST",
    credentials: "omit",
    redirect: "error",
    referrerPolicy: "no-referrer",
    signal: AbortSignal.timeout(10000),
    headers: { Authorization: "Bearer " + token },
  });
  return result.status === 204;
}

// 丢失令牌后仅可回到 Auth，重新核对浏览器当前会话并同源确认。
export function retryLogout() {
  const state = oauth.generateRandomState();
  save(logoutKey, { state });
  location.assign(
    issuer +
      "/connect/logout?" +
      new URLSearchParams({
        client_id: client.client_id,
        post_logout_redirect_uri: origin + "/signed-out",
        state,
      }),
  );
}

export function confirmed(params: URLSearchParams) {
  try {
    consume(logoutKey, params);
    return params.size === 1;
  } catch {
    return false;
  }
}
