import { opsRoot } from "../operations/afterSales";
import { operationsPath } from "../operations/model";
import {
  Monitor,
  AlarmClock,
  PriceTag,
  Wallet,
  Tickets,
  Box,
  Collection,
  Goods,
  User,
} from "@element-plus/icons-vue";

type Access = {
  canSaleOps?: boolean;
  canMessages?: boolean;
  canMarketing?: boolean;
  canFulfill?: boolean;
  canAfterSales?: boolean;
  canOrders?: boolean;
  canPayments?: boolean;
} & Record<"canRead" | "canCatalog" | "canInventory", boolean | undefined>;

const centers = [
  {
    label: "管理中心",
    links: [
      {
        label: "人员管理",
        to: "/system/staff",
        permission: "canRead",
        icon: User,
        description: "员工账号、角色与启停",
      },
    ],
  },
  {
    label: "商品中心",
    links: [
      {
        label: "商品管理",
        to: "/products",
        permission: "canCatalog",
        icon: Goods,
        description: "商品档案、规格与上下架",
      },
      {
        label: "类目与品牌",
        to: "/product/catalog",
        permission: "canCatalog",
        icon: Collection,
        description: "商品分类与品牌资料",
      },
      {
        label: "库存管理",
        to: "/inventory",
        permission: "canInventory",
        icon: Box,
        description: "规格库存与变动流水",
      },
    ],
  },
  {
    label: "交易中心",
    links: [
      {
        label: "订单查询",
        to: "/trade/orders",
        permission: "canOrders",
        icon: Tickets,
        description: "交易快照、预占与关闭原因",
      },
      {
        label: "支付记录",
        to: "/trade/payments",
        permission: "canPayments",
        icon: Wallet,
        description: "模拟流水、到账与库存核对",
      },
      {
        label: "发货管理",
        to: "/trade/fulfillments",
        permission: "canFulfill",
        icon: Box,
        description: "整单发货与签收记录",
      },
      {
        label: "售后管理",
        to: "/trade/after-sales",
        permission: "canAfterSales",
        icon: Box,
        description: "整单退款、退货与验收",
      },
    ],
  },
  {
    label: "营销中心",
    links: [
      {
        label: "秒杀活动",
        to: "/marketing/flash",
        permission: "canMarketing",
        icon: AlarmClock,
        description: "单件限时抢购资格与发放进度",
      },
      {
        label: "优惠券",
        to: "/marketing/coupons",
        permission: "canMarketing",
        icon: PriceTag,
        description: "全场满减券与发放进度",
      },
    ],
  },
  {
    label: "运维中心",
    links: [
      {
        label: "异常消息",
        to: operationsPath,
        permission: "canMessages",
        icon: Monitor,
        description: "营销权益发件核查与恢复",
      },
      {
        label: "售后异常消息",
        to: opsRoot + "exceptions",
        permission: "canSaleOps",
        icon: Monitor,
        description: "定位退款与回补故障",
      },
      {
        label: "业务一致性核查",
        to: opsRoot + "checks",
        permission: "canSaleOps",
        icon: Tickets,
        description: "按单核对消息和业务流水",
      },
      {
        label: "人工处置记录",
        to: opsRoot + "recoveries",
        permission: "canSaleOps",
        icon: AlarmClock,
        description: "查询售后恢复受理记录",
      },
    ],
  },
] as const;

export function visibleCenters(access: Access) {
  return centers
    .map(({ label, links }) => ({
      label,
      links: links.filter((link) => access[link.permission]),
    }))
    .filter((center) => center.links.length);
}

export function currentNavigation(
  groups: ReturnType<typeof visibleCenters>,
  path: string,
) {
  for (const center of groups) {
    const link = center.links.find(
      (item) =>
        (item.to === opsRoot + "checks" && path.startsWith(item.to + "/")) ||
        item.to === path ||
        (item.to === "/trade/after-sales" && path.startsWith(item.to + "/")) ||
        (item.to.startsWith("/marketing/") && path.startsWith(item.to + "/")) ||
        (item.to === "/products" && path.startsWith("/products/")),
    );
    if (link) return { center, link };
  }
}
