<script setup lang="ts">
import {
  marketingEnabled,
  missing,
  yuan,
  type Benefit,
  type Page,
} from "../marketing/model";
import { computed, ref, onMounted, onBeforeUnmount } from "vue";
import { useRouter, onBeforeRouteLeave, onBeforeRouteUpdate } from "vue-router";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import { money } from "../catalog/products";
import { hint } from "../member/state";
import ConfirmAction from "../member/ConfirmAction.vue";
import BasketSummary from "./BasketSummary.vue";
import {
  selection,
  countdown,
  mask,
  pendingKey,
  validNo,
  type Saved,
  type Preview,
  type Receipt,
} from "./model";
const session = useSession(),
  router = useRouter();
const key = pendingKey(session.profile!.id);
const source = selection.value;
const coupons = ref<Benefit[]>([]),
  coupon = ref(""),
  couponError = ref(""),
  nextCoupon = ref<string | null>(),
  loadingCoupons = ref(false);
async function loadCoupons() {
  if (loadingCoupons.value) return;
  loadingCoupons.value = true;
  couponError.value = "";
  try {
    const result = await session.member<Page<Benefit>>(
      "marketing/benefits",
      "GET",
      { kind: "COUPON", cursor: nextCoupon.value || undefined },
    );
    if (!live) return;
    coupons.value.push(
      ...result.items.filter(
        (b) => b.state === "AVAILABLE" && "thresholdCent" in b.rule,
      ),
    );
    nextCoupon.value = result.nextCursor;
  } catch (e) {
    couponError.value = hint(e);
  } finally {
    loadingCoupons.value = false;
  }
}
const back =
  source?.source === "DIRECT" ? "/products/" + source.productId : "/cart";
const busy = ref(false),
  error = ref(""),
  checking = ref(false),
  pending = ref(globalThis.sessionStorage.getItem(key) || ""),
  related = ref("");
const addresses = ref<Saved[]>(),
  chosen = ref(""),
  draft = ref(""),
  version = ref("");
const preview = ref<Preview>(),
  old = ref<number>(),
  now = ref(Date.now());
const remaining = computed(() =>
  preview.value
    ? countdown(
        preview.value.expiresAt,
        Math.max(
          Date.parse(preview.value.expiresAt) - 300000,
          now.value + session.clockOffset,
        ),
      )
    : "00:00",
);
const picker = ref<globalThis.HTMLDialogElement>(),
  confirm = ref<InstanceType<typeof ConfirmAction>>();
let live = true,
  clock = 0,
  timer = 0;
const messages: Record<string, string> = {
  BENEFIT_INVALID: "权益失效，请重新选择",
  BENEFIT_LOCKED: "权益已锁定，请核对原订单",
  THRESHOLD_NOT_MET: "未达到满减门槛，请重新选择",
  PRICE_CHANGED: "价格已变动，请重新核对",
  ADDRESS_CHANGED: "地址已更新，请重查后重新选择",
  CART_CHANGED: "购物车已变化，请返回购物车重新勾选",
  ITEM_CHANGED: "商品或价格已变动，请重新核对",
  SOLD_OUT: "所选商品已售罄",
  UNAVAILABLE_SKU: "所选规格暂不可售",
  EMPTY_SELECTION: "请选择需要购买的商品",
  PREVIEW_EXPIRED: "报价已过期，请重新核对",
  CART_ALREADY_ORDERED: "本次选择已有订单，请查看原单",
};
function failure(e: unknown) {
  const f = e instanceof RequestFailure ? e : undefined;
  error.value =
    f?.code && messages[f.code]
      ? messages[f.code] + (f.traceId ? " · 追踪号 " + f.traceId : "")
      : hint(e);
  if (f?.relatedOrderNo && validNo(f.relatedOrderNo))
    related.value = f.relatedOrderNo;
}
async function quote(refresh = true) {
  if (!source || busy.value || pending.value) return;
  if (preview.value) old.value = preview.value.amountCent;
  preview.value = undefined;
  error.value = "";
  busy.value = true;
  try {
    if (refresh) {
      const book = await session.member<{ items: Saved[]; version: string }>(
        "addresses",
      );
      if (!live) return;
      addresses.value = book.items;
      version.value = book.version;
      if (!book.items.some((x) => x.id === chosen.value))
        chosen.value =
          book.items.find((x) => x.isDefault)?.id || book.items[0]?.id || "";
    }
    if (!chosen.value) return;
    preview.value = await session.member<Preview>("order-previews", "POST", {
      ...source,
      ...(coupon.value ? { benefitId: coupon.value } : {}),
      addressId: chosen.value,
      addressVersion: version.value,
    });
  } catch (e) {
    failure(e);
  } finally {
    busy.value = false;
  }
}
async function cancel() {
  if (!picker.value?.open) return true;
  if (draft.value !== chosen.value && !(await confirm.value?.ask()))
    return false;
  picker.value.close();
  return true;
}
onBeforeRouteLeave(cancel);
onBeforeRouteUpdate(cancel);
function choose() {
  chosen.value = draft.value;
  picker.value?.close();
  void quote(false);
}
function done(r: Receipt) {
  if (!live || !validNo(r.orderNo)) return;
  globalThis.sessionStorage.removeItem(key);
  selection.value = undefined;
  void router.replace("/orders/" + r.orderNo);
}
async function lookup(attempt = 1) {
  if (!pending.value || busy.value || !live) return;
  checking.value = true;
  busy.value = true;
  try {
    done(
      await session.member<Receipt>(
        "order-previews/" + pending.value + "/result",
      ),
    );
  } catch (e) {
    error.value =
      "尚未核实提交结果，请先查看我的订单。" +
      (e instanceof RequestFailure && e.traceId ? "追踪号 " + e.traceId : "");
    if (live && attempt < 5)
      timer = globalThis.window.setTimeout(
        () => void lookup(attempt + 1),
        2000,
      );
    else checking.value = false;
  } finally {
    busy.value = false;
  }
}
async function submit() {
  if (
    !live ||
    !preview.value ||
    busy.value ||
    checking.value ||
    remaining.value === "00:00"
  )
    return;
  const id = preview.value.previewId;
  if (pending.value && pending.value !== id) return;
  busy.value = true;
  error.value = "";
  try {
    globalThis.sessionStorage.setItem(key, id);
    pending.value = id;
    done(await session.member<Receipt>("orders", "POST", { previewId: id }));
  } catch (e) {
    if (!live) return;
    if (
      e instanceof RequestFailure &&
      ["conflict", "invalid", "missing", "forbidden"].includes(e.kind)
    ) {
      globalThis.sessionStorage.removeItem(key);
      pending.value = "";
      old.value = preview.value.amountCent;
      preview.value = undefined;
      failure(e);
    } else if (pending.value) {
      busy.value = false;
      void lookup();
      return;
    } else error.value = "无法保存核对标识，本次未提交";
  } finally {
    if (!checking.value) busy.value = false;
  }
}
async function abandon() {
  if (
    await confirm.value?.ask(
      "请先核实我的订单。重新购买可能再次下单。",
      "已核对，返回选购",
      "继续核对",
    )
  ) {
    globalThis.sessionStorage.removeItem(key);
    selection.value = undefined;
    void router.replace("/products");
  }
}
onMounted(() => {
  clock = globalThis.window.setInterval(() => (now.value = Date.now()), 1000);
  if (pending.value) void lookup();
  else {
    void quote();
    if (marketingEnabled && source && !source.benefitId) void loadCoupons();
  }
});
onBeforeUnmount(() => {
  live = false;
  globalThis.clearInterval(clock);
  globalThis.clearTimeout(timer);
});
</script>
<template>
  <section class="member-page checkout">
    <div class="member-title">
      <h1>确认订单</h1>
      <RouterLink to="/orders">我的订单 →</RouterLink>
    </div>
    <p v-if="busy || checking" role="status">
      {{
        checking
          ? "正在核对订单…"
          : pending
            ? "正在提交，请勿重复操作…"
            : "正在核实地址和价格…"
      }}
    </p>
    <p v-if="error" role="alert" class="message">{{ error }}</p>
    <div class="member-card" v-if="pending && !checking && !busy">
      <button @click="lookup()">继续核对</button
      ><button v-if="preview && remaining !== '00:00'" @click="submit">
        按原确认号重试
      </button>
      <button v-else @click="abandon">已核对订单，重新选购</button>
    </div>
    <RouterLink v-else-if="related" :to="'/orders/' + related"
      >查看原单 →</RouterLink
    >
    <div v-else-if="!pending && !busy && !preview" class="member-card">
      <template v-if="!source"
        >购买信息已失效，请重新选择。<RouterLink to="/products"
          >去选购</RouterLink
        ></template
      >
      <template v-else-if="addresses?.length === 0"
        >请先添加收货地址。<RouterLink to="/account/addresses"
          >新增地址 →</RouterLink
        ></template
      >
      <template v-else
        ><RouterLink :to="back">返回重新选择</RouterLink
        ><button @click="quote()">重新核对</button
        ><button
          v-if="addresses?.length"
          @click="
            draft = chosen;
            picker?.showModal();
          "
        >
          更换地址
        </button></template
      >
    </div>
    <div
      v-if="
        marketingEnabled && source && !source.benefitId && !pending && !related
      "
      class="member-card"
    >
      <label
        >优惠券
        <select
          v-model="coupon"
          :disabled="busy"
          @change="quote(false)"
          style="
            max-width: 100%;
            padding: 10px;
            border: 1px solid #ddd;
            border-radius: 10px;
          "
        >
          <option value="">不使用优惠券</option>
          <option
            v-for="c in coupons"
            :key="c.benefitId"
            :value="c.benefitId"
            :disabled="!!preview && missing(c, preview.subtotalCent) > 0"
          >
            {{ c.title }} ·
            {{ "reductionCent" in c.rule ? yuan(c.rule.reductionCent) : "" }}
            {{
              preview && missing(c, preview.subtotalCent)
                ? "还差 " + yuan(missing(c, preview.subtotalCent))
                : ""
            }}
          </option>
        </select></label
      >
      <span v-if="couponError" role="alert">{{ couponError }}</span>
      <button
        v-if="nextCoupon || couponError"
        :disabled="loadingCoupons"
        @click="loadCoupons"
      >
        加载优惠券
      </button>
    </div>
    <div v-if="preview" class="columns">
      <div>
        <BasketSummary :value="preview"
          ><button
            :disabled="!!pending || busy"
            @click="
              draft = chosen;
              picker?.showModal();
            "
          >
            更换地址
          </button></BasketSummary
        >
        <RouterLink :to="back"
          >← 返回{{
            source?.source === "DIRECT" ? "商品详情" : "购物车"
          }}</RouterLink
        >
      </div>
      <aside class="member-card">
        <h2>订单金额</h2>
        <p>
          商品金额 <b>{{ money(preview.subtotalCent) }}</b>
        </p>
        <p>
          <span v-if="preview.promotion"
            >{{ preview.promotion.title }} · −{{ money(preview.discountCent) }}
            {{ source?.benefitId ? " · 秒杀单不可叠加优惠券" : "" }}<br /></span
          >运费 <b>{{ money(preview.freightCent) }}</b>
        </p>
        <p v-if="old !== undefined && old !== preview.amountCent" role="alert">
          价格变动 {{ money(old) }} → {{ money(preview.amountCent) }}
        </p>
        <p>
          应付 <strong>{{ money(preview.amountCent) }}</strong>
        </p>
        <small
          >提交后确认库存。{{
            source?.source === "CART" ? "购物车商品将保留。" : ""
          }}</small
        >
        <div v-if="!pending" class="paybar">
          <span>报价剩余 {{ remaining }}</span>
          <button class="primary" v-if="remaining === '00:00'" @click="quote()">
            报价过期，重新核对
          </button>
          <button v-else class="primary" :disabled="busy" @click="submit">
            提交订单 {{ money(preview.amountCent) }}
          </button>
        </div>
      </aside>
    </div>
    <dialog
      class="address-drawer"
      ref="picker"
      aria-label="选择收货地址"
      @cancel.prevent="cancel"
    >
      <h2>选择收货地址</h2>
      <label class="option" v-for="a in addresses" :key="a.id"
        ><input type="radio" :value="a.id" v-model="draft" name="shipping" />{{
          a.recipient
        }}
        · {{ mask(a.phone) }} {{ a.isDefault ? "默认" : "" }}<br />{{
          a.province
        }}
        {{ a.city }} {{ a.district }} {{ a.detail }}</label
      >
      <div class="member-actions">
        <button @click="cancel">取消</button
        ><button class="primary" @click="choose">使用此地址</button>
      </div>
    </dialog>
    <ConfirmAction ref="confirm" />
  </section>
</template>
<style scoped lang="scss">
.columns {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 22px;
  align-items: start;
}
aside.member-card {
  justify-content: stretch;
  grid-template-columns: minmax(0, 1fr);
}
aside.member-card,
.paybar {
  display: grid;
  gap: 14px;
}
aside {
  position: sticky;
  top: 92px;
  p {
    display: flex;
    justify-content: space-between;
  }
  h2 {
    margin: 0;
  }
}
.paybar {
  text-align: center;
  font-size: 14px;
}
.option {
  display: block;
  padding: 12px;
  border-bottom: 1px solid #ddd;
  margin-bottom: 14px;
  input {
    margin-right: 10px;
    accent-color: #b64114;
  }
}
@media (max-width: 760px) {
  .columns {
    grid-template-columns: minmax(0, 1fr);
    padding-bottom: 110px;
  }
  aside {
    position: static;
  }
  .paybar {
    position: fixed;
    bottom: 0;
    left: 0;
    right: 0;
    padding: 12px 16px calc(12px + env(safe-area-inset-bottom));
    background: white;
    box-shadow: 0 -6px 28px #34200b12;
    z-index: 3;
    gap: 6px;
  }
}
</style>
