import { ref, shallowRef, onMounted, onBeforeUnmount } from "vue";
import { RequestFailure } from "../api/client";
import { useSession } from "../auth/session";

export function hint(e: unknown) {
  if (!(e instanceof RequestFailure)) return "请求失败，请重新查询";
  const label =
    e.code === "LIMIT_EXCEEDED"
      ? "已达到数量上限"
      : e.code === "ITEM_UNAVAILABLE"
        ? "商品已失效"
        : ((
            {
              conflict: "数据已更改，请重新查询后确认",
              invalid: "请检查输入内容",
              missing: "记录不存在",
              forbidden: "无权访问",
              login: "请重新登录",
              unavailable: "服务暂不可用",
              limited: "操作过于频繁",
            } as Partial<Record<RequestFailure["kind"], string>>
          )[e.kind] ?? "结果暂无法确认，请重新查询");
  return label + (e.traceId ? " · 追踪号 " + e.traceId : "");
}
export function useCollection<T extends { version: string }>(path: string) {
  const session = useSession(),
    data = shallowRef<T>(),
    busy = ref(false),
    error = ref(""),
    stale = ref(false);
  let live = true;
  onBeforeUnmount(() => {
    live = false;
  });
  async function load(saved = false) {
    if (busy.value || !live) return;
    busy.value = true;
    error.value = "";
    try {
      const value = await session.member<T>(path);
      if (live) {
        data.value = value;
        stale.value = false;
      }
    } catch (e) {
      stale.value = true;
      error.value = (saved ? "已保存，重新加载失败。" : "") + hint(e);
    } finally {
      busy.value = false;
    }
  }
  async function write(
    target: string,
    method: "POST" | "PUT" | "DELETE",
    fields: object = {},
  ) {
    if (busy.value || !data.value || stale.value || !live) return false;
    busy.value = true;
    error.value = "";
    try {
      await session.member(target, method, {
        ...fields,
        version: data.value.version,
      });
    } catch (e) {
      error.value = hint(e);
      stale.value = true;
      return false;
    } finally {
      busy.value = false;
    }
    await load(true);
    return live;
  }
  onMounted(() => load());
  return { data, busy, error, stale, load, write };
}
export const normalizePhone = (s: string) => s.trim().replace(/[ -]/g, "");
export function validQuantity(s: string) {
  return /^[1-9]\d?$/.test(s);
}
