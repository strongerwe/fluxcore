import { firstCheck } from "../marketing/firstCheck";
import { accessPath, publicOffer } from "../marketing/model";
import { pendingKey, selection } from "../orders/model";
import { privateTarget } from "../member/routes";
import { ref, shallowRef } from "vue";
import { defineStore } from "pinia";
import { createClient, RequestFailure } from "../api/client";
import * as protocol from "./protocol";

interface Profile {
  id: string;
  login: string;
  displayName: string;
}

export function identity(data: Profile, subject: string): Profile {
  if (
    !data ||
    typeof data.id !== "string" ||
    subject !== "customer:" + data.id ||
    typeof data.login !== "string" ||
    typeof data.displayName !== "string"
  )
    throw new Error();
  const { id, login, displayName } = data;
  return { id, login, displayName };
}

const resumeKey = "mall.resume";
const uncertain = "本地已退出，服务端注销未确认";
export const useSession = defineStore("mall", () => {
  const flashCheck = firstCheck();
  const profile = shallowRef<Profile>();
  const message = ref(""),
    busy = ref(false),
    leaving = ref(false),
    pendingLogout = ref(false),
    signedOut = ref(false),
    active = ref(false);
  const destination = ref("/");
  let token = "",
    subject = "",
    generation = 0,
    refreshing: Promise<void> | undefined;
  const request = createClient(undefined, () => token);
  let channel: BroadcastChannel;
  const clockOffset = ref(0);
  function reset(reason: string) {
    selection.value = undefined;
    if (profile.value) sessionStorage.removeItem(pendingKey(profile.value.id));
    generation++;
    flashCheck.clear();
    refreshing = undefined;
    token = subject = "";
    profile.value = undefined;
    leaving.value = false;
    active.value = busy.value = pendingLogout.value = signedOut.value = false;
    message.value = reason;
    sessionStorage.removeItem(resumeKey);
    protocol.clearTransactions();
  }
  async function load(epoch: number) {
    try {
      const result = await request<{ code: string; data: Profile }>("me");
      if (epoch !== generation) return;
      if (result.data.code !== "OK") throw new Error();
      profile.value = identity(result.data.data, subject);
      message.value = "";
      sessionStorage.setItem(resumeKey, "1");
    } catch (error) {
      if (epoch !== generation) return;
      if (!(error instanceof RequestFailure)) {
        reset("身份校验失败，请重新登录");
        return;
      }
      if (error.kind === "login") {
        reset("登录已失效，请重新登录");
        return;
      }
      profile.value = undefined;
      const hints: Partial<Record<RequestFailure["kind"], string>> = {
        forbidden: "无商城访问权限",
        unavailable: "身份服务暂不可用（503）",
        timeout: "查询超时，请检查网络",
        network: "网络连接失败",
        limited: error.retryAfter
          ? `请求过于频繁（429），请等待 ${error.retryAfter} 秒`
          : "请求过于频繁（429），请稍后再试",
      };
      const hint = hints[error.kind] ?? "身份查询失败";
      message.value =
        hint + (error.traceId ? " · 追踪号 " + error.traceId : "");
    }
  }
  function refresh() {
    if (!token) return;
    const epoch = generation;
    refreshing ??= load(epoch).finally(() => {
      if (epoch === generation) refreshing = undefined;
    });
    return refreshing;
  }
  async function login() {
    if (busy.value) return;
    destination.value = protocol.targetPath(
      location.pathname + location.search + location.hash,
    );
    reset("");
    busy.value = true;
    const epoch = generation;
    try {
      await protocol.authorize(destination.value, () => generation === epoch);
    } catch {
      if (epoch === generation) reset("无法启动认证，请检查本机入口");
    }
  }
  async function leave() {
    if (!token || busy.value) return;
    const credential = token;
    reset("");
    const epoch = generation;
    leaving.value = busy.value = true;
    channel.postMessage("logout");
    let success = false;
    try {
      success = await protocol.endSession(credential);
    } catch {
      // 超时或网络失败无法证明注销成功，不重放请求。
    }
    if (epoch !== generation) return;
    if (success) channel.postMessage("confirmed");
    reset(success ? "已退出登录" : uncertain);
    signedOut.value = success;
    pendingLogout.value = !success;
  }
  function retryLogout() {
    if (pendingLogout.value) protocol.retryLogout();
  }
  async function initialize() {
    const { pathname, search, hash } = location;
    const params = new URLSearchParams(hash ? "" : search);
    if (pathname === "/auth/callback" || pathname === "/signed-out")
      history.replaceState(null, "", pathname);
    channel = new BroadcastChannel("fluxcore.mall");
    channel.onmessage = ({ data }) => {
      if (data === "confirmed") {
        if (pendingLogout.value) reset("已退出登录");
        return;
      }
      if (data !== "logout") return;
      reset(uncertain);
      pendingLogout.value = true;
    };
    window.addEventListener("focus", () => {
      if (profile.value && !message.value) void refresh();
    });
    window.addEventListener("pageshow", (e) => {
      if (e.persisted) location.reload();
    });
    window.addEventListener("pagehide", () => {
      generation++;
      flashCheck.clear();
      token = subject = "";
      profile.value = undefined;
      channel.close();
    });
    if (
      pathname === "/signed-out" ||
      sessionStorage.getItem(protocol.logoutKey)
    ) {
      const success = pathname === "/signed-out" && protocol.confirmed(params);
      reset(success ? "已退出登录" : uncertain);
      signedOut.value = success;
      pendingLogout.value = !success;
    } else if (pathname === "/auth/callback") {
      await handleCallback(params);
    } else {
      protocol.clearTransactions();
      destination.value = protocol.targetPath(pathname + search + hash);
      if (
        (publicOffer(destination.value) ||
          privateTarget(destination.value) ||
          pathname === "/" ||
          destination.value.startsWith("/products")) &&
        sessionStorage.getItem(resumeKey)
      )
        await login();
    }
  }
  async function handleCallback(params: URLSearchParams) {
    sessionStorage.removeItem(resumeKey);
    busy.value = true;
    const epoch = generation;
    try {
      const result = await protocol.exchange(params);
      if (epoch !== generation) return;
      token = result.token;
      subject = result.subject;
      destination.value = result.path;
      active.value = true;
      await refresh();
      if (
        epoch === generation &&
        profile.value &&
        destination.value === "/#categories"
      )
        location.hash = "categories";
    } catch (error) {
      if (epoch === generation)
        reset(
          error instanceof RequestFailure && error.kind === "unavailable"
            ? "认证服务暂不可用（503），请稍后重新登录"
            : error instanceof TypeError ||
                (error instanceof Error && error.name === "TimeoutError")
              ? "认证网络异常，请重新登录"
              : "授权失败或已超时，请重新登录",
        );
    } finally {
      if (epoch === generation) busy.value = false;
    }
  }
  async function member<T>(
    path: string,
    method: "GET" | "POST" | "PUT" | "DELETE" = "GET",
    body?: unknown,
  ): Promise<T> {
    return (await memberResponse<T>(path, method, body)).data;
  }
  async function sale<T>(path: string, data?: unknown, key?: string) {
    if (
      !token ||
      !profile.value ||
      !/^(orders\/FC[A-F0-9]{32}\/after-sales|after-sales\/(requests\/[a-f0-9-]{36}|AS[A-F0-9]{32}(\/(withdraw|return-shipment))?))$/.test(
        path,
      )
    )
      throw new RequestFailure("forbidden");
    const epoch = generation;
    try {
      const res = await request<{ code: string; data: T }>(
        path,
        key ? "POST" : "GET",
        data,
        key,
      );
      if (epoch !== generation || res.data?.code !== "OK" || !res.data.data)
        throw new RequestFailure("network", res.traceId);
      return res.data.data;
    } catch (e) {
      if (epoch === generation && e instanceof RequestFailure) {
        if (e.kind === "login") reset("登录已失效，请重新登录");
        if (e.kind === "forbidden") await refresh();
      }
      throw e;
    }
  }
  async function memberResponse<T>(
    path: string,
    method: "GET" | "POST" | "PUT" | "DELETE" = "GET",
    body?: unknown,
  ) {
    if (
      !profile.value ||
      !token ||
      (!(path === "search/orders" && method === "GET") &&
        !accessPath(path, method) &&
        !/^(orders(\/FC[A-F0-9]{32}(\/(cancel|simulate-payment|receive))?)?|order-previews(\/[a-f0-9-]{36}\/result)?|addresses(\/[1-9]\d*(\/default)?)?|cart(\/version|\/items(\/[1-9]\d*)?)?)$/.test(
          path,
        ))
    )
      throw new RequestFailure("path");
    const epoch = generation;
    try {
      const result = await request<{ code: string; data: T }>(
        path,
        method,
        body,
      );
      if (
        epoch !== generation ||
        result.data?.code !== "OK" ||
        result.data.data == null
      )
        throw new RequestFailure("network", result.traceId);
      if (result.serverDate && Number.isFinite(Date.parse(result.serverDate)))
        clockOffset.value = Date.parse(result.serverDate) - Date.now();
      return { status: result.status, data: result.data.data };
    } catch (error) {
      if (
        epoch === generation &&
        error instanceof RequestFailure &&
        error.kind === "login"
      )
        reset("登录已失效，请重新登录");
      throw error;
    }
  }
  return {
    clockOffset,
    member,
    memberResponse,
    sale,
    flashCheck,
    profile,
    active,
    busy,
    message,
    signedOut,
    pendingLogout,
    destination,
    initialize,
    login,
    leave,
    leaving,
    retryLogout,
    refresh,
  };
});
