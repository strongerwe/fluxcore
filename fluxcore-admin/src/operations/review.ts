import { ref, type Ref } from "vue";
import { statuses, type Detail } from "./model";

type Review = {
  fresh: boolean;
  tone: "reading" | "success" | "warning" | "danger";
  text: string;
};

const delays = [2000, 5000];

function consistent(item: Detail, event: string) {
  if (
    item.eventId !== event ||
    item.eligible !== false ||
    !Object.hasOwn(statuses, item.status) ||
    !Array.isArray(item.history) ||
    !item.sampledAt ||
    item.conflict !== (item.outcome === "CONFLICT")
  )
    return false;
  switch (item.outcome) {
    case "GRANTED":
      return item.inboxPresent && item.benefitPresent;
    case "EXPIRED":
      return item.inboxPresent && item.benefitPresent === false;
    case "UNRESOLVED":
      return item.inboxPresent === false && item.benefitPresent === false;
    case "CONFLICT":
      return true;
    default:
      return false;
  }
}

function result(item: Detail): Review {
  if (item.conflict || item.status === "DEAD")
    return {
      fresh: true,
      tone: "danger",
      text: item.conflict
        ? "恢复已受理，证据冲突，请人工核查。"
        : "恢复已受理，本轮发送再次耗尽，请核对发放证据。",
    };
  if (item.outcome === "GRANTED")
    return { fresh: true, tone: "success", text: "✓ 恢复已受理，权益已发放。" };
  return {
    fresh: true,
    tone: "warning",
    text:
      item.outcome === "EXPIRED"
        ? "恢复已受理，优惠券已过期，未发放。"
        : "恢复已受理，发放结果待核实。请稍后重新检查。",
  };
}

export function useGrantReview(
  detail: Ref<Detail | undefined>,
  read: (event: string) => Promise<Detail>,
  describe: (e: unknown) => string,
) {
  const review = ref<Review>();
  const checking = ref(false);
  let timer: ReturnType<typeof setTimeout> | undefined;
  let generation = 0;

  function reset() {
    ++generation;
    clearTimeout(timer);
    checking.value = false;
    review.value = undefined;
  }

  // 只有匹配的受理回执能启动自动核对。手动检查接管等待中的定时器。
  async function check(manual = false, step = 0) {
    const event = detail.value?.eventId;
    if (!event || checking.value) return;
    clearTimeout(timer);
    const current = ++generation;
    const fresh = review.value?.fresh ?? false;
    checking.value = true;
    review.value = {
      fresh,
      tone: "reading",
      text: manual
        ? "恢复已受理，正在重新核对发放结果…"
        : `恢复已受理，正在核对发放结果（第 ${step + 1} 次，共 ${delays.length + 1} 次）`,
    };
    try {
      const item = await read(event);
      if (current !== generation || detail.value?.eventId !== event) return;
      if (!consistent(item, event)) {
        review.value = {
          fresh,
          tone: "warning",
          text: "恢复已受理，最新证据不一致，请重新检查。",
        };
        return;
      }
      detail.value = item;
      if (
        !manual &&
        item.outcome === "UNRESOLVED" &&
        item.status !== "DEAD" &&
        step < delays.length
      ) {
        review.value = {
          fresh: true,
          tone: "reading",
          text: `恢复已受理，发放结果待核实。${delays[step] / 1000} 秒后自动检查。`,
        };
        timer = setTimeout(() => void check(false, step + 1), delays[step]);
      } else review.value = result(item);
    } catch (e) {
      if (current === generation)
        review.value = {
          fresh,
          tone: "warning",
          text: "恢复已受理，最新结果暂不可用。" + describe(e),
        };
    } finally {
      if (current === generation) checking.value = false;
    }
  }
  return { review, checking, check, reset };
}
