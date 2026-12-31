import { opsEnabled, validOps } from "../operations/afterSales";
import {
  operationsEnabled,
  messageAccess,
  clearPending,
} from "../operations/model";
import { marketingEnabled, uuid } from "../marketing/model";
import {
  fulfillmentEnabled,
  ordersEnabled,
  paymentsEnabled,
} from "../orders/model";
import { inventoryPermission } from "../inventory/model";
import { computed, ref, shallowRef } from "vue";
import { defineStore } from "pinia";
import { createClient, RequestFailure } from "../api/client";
import { catalogEnabled, inventoryEnabled } from "../catalog/routes";
import { permissionFor } from "../catalog/model";
import * as protocol from "./protocol";

interface Profile {
  id: string;
  login: string;
  displayName: string;
  role: "ADMIN" | "READ_ONLY";
  permissions: string[];
}
export function identity(data: Profile, subject: string): Profile {
  if (
    !data ||
    typeof data.id !== "string" ||
    subject !== "staff:" + data.id ||
    typeof data.login !== "string" ||
    typeof data.displayName !== "string" ||
    !["ADMIN", "READ_ONLY"].includes(data.role) ||
    !Array.isArray(data.permissions) ||
    !data.permissions.includes("self:read") ||
    !data.permissions.every((p) => typeof p === "string")
  )
    throw new Error();
  const { id, login, displayName, role, permissions } = data;
  return { id, login, displayName, role, permissions };
}

const resumeKey = "admin.resume";
const uncertain = "本地已退出，服务端注销未确认";
export const useSession = defineStore("admin", () => {
  const profile = shallowRef<Profile>();
  const message = ref(""),
    busy = ref(false),
    leaving = ref(false),
    pendingLogout = ref(false),
    signedOut = ref(false),
    active = ref(false);
  const destination = ref("/");
  const canRead = computed(
    () => !message.value && profile.value?.permissions.includes("staff:read"),
  );
  const denied = ref(false),
    checkingPermissions = ref(false);
  const canProduct = (action: "read" | "write" | "publish") =>
    Boolean(
      catalogEnabled &&
      !message.value &&
      profile.value?.permissions.includes("product:" + action),
    );
  const canCatalog = computed(() => canProduct("read"));
  const canMarketing = computed(
    () =>
      marketingEnabled &&
      !message.value &&
      !!profile.value?.permissions.includes("marketing:read"),
  );
  const canRunMarketing = computed(
    () =>
      canMarketing.value &&
      canCatalog.value &&
      !!profile.value?.permissions.includes("marketing:write"),
  );
  const canMessages = computed(
    () =>
      operationsEnabled &&
      !message.value &&
      !!profile.value?.permissions.includes("marketing-message:read"),
  );
  const canRequeue = computed(
    () =>
      canMessages.value &&
      profile.value?.role === "ADMIN" &&
      profile.value.permissions.includes("marketing-message:requeue"),
  );
  async function marketing<T>(
    path: string,
    method: "GET" | "POST" | "PUT" = "GET",
    data?: unknown,
  ): Promise<T> {
    const grant = path.startsWith("grant-");
    const permitted = () =>
      grant
        ? messageAccess(path, method, canMessages.value, canRequeue.value)
        : canMarketing.value &&
          ((method === "GET" && !path.startsWith("operations/")) ||
            canRunMarketing.value);
    if (
      !token ||
      !permitted() ||
      (!grant &&
        !new RegExp(
          "^(campaigns(/" +
            uuid +
            "(/(publish|stop|progress))?)?|operations/" +
            uuid +
            ")$",
        ).test(path))
    )
      throw new RequestFailure("forbidden");
    const epoch = generation;
    try {
      const res = await request<{ code: string; data: T }>(
        "marketing/" + path,
        method,
        data,
      );
      if (
        epoch !== generation ||
        !permitted() ||
        res.data.code !== "OK" ||
        !res.data.data
      )
        throw new RequestFailure("http", res.traceId);
      return res.data.data;
    } catch (e) {
      if (epoch === generation && e instanceof RequestFailure) {
        if (e.kind === "login") reset("登录已失效，请重新登录");
        if (e.kind === "forbidden") await refresh();
      }
      throw e;
    }
  }
  const canSaleOps = computed(
    () =>
      opsEnabled &&
      !message.value &&
      !!profile.value?.permissions.includes("after-sales-ops:read"),
  );
  async function saleOps<T>(path: string, params: Record<string, string>) {
    if (!token || !canSaleOps.value || !validOps(path))
      throw new RequestFailure("forbidden");
    const epoch = generation;
    try {
      const res = await request<{ code: string; data: T }>(
        path.slice(1),
        "GET",
        params,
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
  const canAfterSales = computed(
    () =>
      fulfillmentEnabled &&
      import.meta.env.VITE_AFTER_SALES_LOCAL === "true" &&
      !message.value &&
      !!profile.value?.permissions.includes("after-sales:read"),
  );
  async function sale<T>(path: string, data?: unknown, key?: string) {
    if (
      !token ||
      !profile.value ||
      !canAfterSales.value ||
      !/^after-sales(\/(requests\/[a-f0-9-]{36}|AS[A-F0-9]{32}(\/(review|inspection))?))?$/.test(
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
  const canFulfill = computed(
    () =>
      fulfillmentEnabled &&
      !message.value &&
      !!profile.value?.permissions.includes("fulfillment:read"),
  );
  const canShip = computed(
    () =>
      canFulfill.value &&
      profile.value?.role === "ADMIN" &&
      profile.value.permissions.includes("fulfillment:ship"),
  );
  async function fulfillment<T>(
    no: string,
    data?: unknown,
    ship = false,
  ): Promise<T> {
    const allowed = () => canFulfill.value && (!ship || canShip.value);
    if (!token || !allowed() || ((ship || no) && !/^FC[A-F0-9]{32}$/.test(no)))
      throw new RequestFailure("forbidden");
    const epoch = generation;
    try {
      const res = await request<{ code: string; data: T }>(
        "fulfillments" + (no ? "/" + no : "") + (ship ? "/ship" : ""),
        ship ? "POST" : "GET",
        data,
      );
      if (
        epoch !== generation ||
        !allowed() ||
        res.data?.code !== "OK" ||
        !res.data.data
      )
        throw new RequestFailure("http", res.traceId);
      return res.data.data;
    } catch (e) {
      if (epoch === generation && e instanceof RequestFailure) {
        if (e.kind === "login") reset("登录已失效，请重新登录");
        if (e.kind === "forbidden") await refresh();
      }
      throw e;
    }
  }
  const canOrders = computed(
    () =>
      ordersEnabled &&
      !message.value &&
      !!profile.value?.permissions.includes("order:read"),
  );
  const canPayments = computed(
    () =>
      paymentsEnabled &&
      canOrders.value &&
      !!profile.value?.permissions.includes("payment:read"),
  );
  async function order<T>(no: string, payment = false): Promise<T> {
    if (payment && !canPayments.value) throw new RequestFailure("forbidden");
    if (!canOrders.value || !token || !/^FC[A-F0-9]{32}$/.test(no))
      throw new RequestFailure("path");
    const epoch = generation;
    try {
      const res = await request<{ code: string; data: T }>(
        (payment ? "payments/by-order/" : "orders/") + no,
      );
      if (
        epoch !== generation ||
        !canOrders.value ||
        (payment && !canPayments.value) ||
        res.data.code !== "OK" ||
        !res.data.data
      )
        throw new RequestFailure("http", res.traceId);
      return res.data.data;
    } catch (e) {
      if (epoch === generation && e instanceof RequestFailure) {
        if (e.kind === "login") reset("登录已失效，请重新登录");
        if (e.kind === "forbidden") await refresh();
      }
      throw e;
    }
  }
  async function searchOrders<T>(
    params: Record<string, unknown>,
    progress = false,
  ): Promise<T> {
    if (!canOrders.value || !token) throw new RequestFailure("forbidden");
    const epoch = generation;
    try {
      const res = await request<{ code: string; data: T }>(
        progress ? "search/orders/progress" : "search/orders",
        "GET",
        params,
      );
      if (
        epoch !== generation ||
        !canOrders.value ||
        res.data.code !== "OK" ||
        !res.data.data
      )
        throw new RequestFailure("http", res.traceId);
      return res.data.data;
    } catch (e) {
      if (epoch === generation && e instanceof RequestFailure) {
        if (e.kind === "login") reset("登录已失效，请重新登录");
        if (e.kind === "forbidden") await refresh();
      }
      throw e;
    }
  }
  const canInventory = computed(
    () =>
      canCatalog.value &&
      inventoryEnabled &&
      !!profile.value?.permissions.includes("inventory:read"),
  );
  const canEdit = computed(() => canCatalog.value && canProduct("write"));
  const canPublish = computed(() => canCatalog.value && canProduct("publish"));
  let token = "",
    subject = "",
    generation = 0,
    refreshing: Promise<void> | undefined;
  const request = createClient(undefined, () => token);
  let channel: BroadcastChannel;
  function reset(reason: string) {
    generation++;
    denied.value = checkingPermissions.value = false;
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
      if (!canMessages.value) clearPending();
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
      if (error.kind === "forbidden") profile.value = undefined;
      const hints: Partial<Record<RequestFailure["kind"], string>> = {
        forbidden: "无后台访问权限",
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
  async function staffRequest<T>(
    path: string,
    method: "GET" | "POST" | "PUT",
    data: unknown,
  ) {
    const epoch = generation;
    if (
      !canRead.value ||
      !token ||
      !(
        path === "staff" ||
        /^staff\/[1-9]\d*\/(profile|role|status)$/.test(path)
      )
    )
      throw new RequestFailure("path");
    try {
      const response = await request<{ code: string; data: T }>(
        path,
        method,
        data,
      );
      if (generation !== epoch || response.data.code !== "OK")
        throw new RequestFailure("http");
      return response.data.data;
    } catch (error) {
      if (epoch === generation && error instanceof RequestFailure) {
        if (error.kind === "login") reset("登录已失效，请重新登录");
        if (error.kind === "forbidden") await refresh();
      }
      throw error;
    }
  }
  async function catalogRequest<T>(
    path: string,
    method: "GET" | "POST" | "PUT" = "GET",
    data?: unknown,
  ): Promise<T> {
    const permission = permissionFor(path, method);
    const stock = inventoryPermission(path, method);
    const permitted = () =>
      permission
        ? canProduct(permission)
        : !!(
            stock &&
            canInventory.value &&
            profile.value?.permissions.includes("inventory:" + stock)
          );
    if (!canCatalog.value || !permitted() || !token || denied.value)
      throw new RequestFailure("path");
    const epoch = generation;
    try {
      const result = await request<{ code: string; data: T }>(
        path,
        method,
        data,
      );
      if (
        epoch !== generation ||
        denied.value ||
        !permitted() ||
        result.data?.code !== "OK" ||
        result.data.data == null
      )
        throw new RequestFailure("http", result.traceId);
      return result.data.data;
    } catch (error) {
      if (epoch === generation && error instanceof RequestFailure) {
        if (error.kind === "login") reset("登录已失效，请重新登录");
        if (error.kind === "forbidden" && !denied.value) {
          denied.value = checkingPermissions.value = true;
          try {
            await refresh();
          } finally {
            if (epoch === generation) checkingPermissions.value = false;
          }
        }
      }
      throw error;
    }
  }
  async function login() {
    if (busy.value) return;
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
    clearPending();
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
    channel = new BroadcastChannel("fluxcore.admin");
    channel.onmessage = () => {
      clearPending();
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
        destination.value === pathname + search + hash &&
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
  return {
    profile,
    canRead,
    // 创建请求包含初始密码，避免作为 Pinia action 的参数进入调试时间线。
    staff: { request: staffRequest },
    catalog: { request: catalogRequest },
    canCatalog,
    marketing,
    canMessages,
    canRequeue,
    canMarketing,
    canRunMarketing,
    canFulfill,
    sale,
    canSaleOps,
    saleOps,
    canAfterSales,
    canShip,
    fulfillment,
    canOrders,
    canPayments,
    order,
    searchOrders,
    canInventory,
    canEdit,
    canPublish,
    denied,
    checkingPermissions,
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
