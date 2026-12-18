import { onUnmounted, ref, shallowRef } from "vue";
import { useSession } from "../auth/session";
import { message, type LabelType, type Page } from "./model";

export function usePage<T>(path: LabelType | "products") {
  const session = useSession(),
    result = shallowRef<Page<T>>(),
    loading = ref(false),
    error = ref(""),
    keyword = ref(""),
    code = ref("");
  let sequence = 0;
  onUnmounted(() => sequence++);
  async function load(page = 1) {
    const ticket = ++sequence;
    loading.value = true;
    error.value = "";
    result.value = undefined;
    const data = {
      page,
      size: 20,
      ...(keyword.value.trim() ? { keyword: keyword.value.trim() } : {}),
      ...(code.value ? { code: code.value } : {}),
    };
    try {
      const value = await session.catalog.request<Page<T>>(path, "GET", data);
      if (ticket !== sequence) return;
      if (
        !Array.isArray(value.items) ||
        value.page !== page ||
        !Number.isSafeInteger(value.total)
      )
        throw new Error();
      if (page > 1 && !value.items.length) {
        void load(Math.max(1, Math.ceil(value.total / value.size)));
        return;
      }
      result.value = value;
    } catch (e) {
      if (ticket === sequence) error.value = message(e);
    } finally {
      if (ticket === sequence) loading.value = false;
    }
  }
  return { result, loading, error, keyword, code, load };
}
