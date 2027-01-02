import type { Dish } from "@/api/dish";

export const supplyLabels: Record<Dish["supplyStatus"], string> = {
  AVAILABLE: "在售",
  SOLD_OUT: "已售罄",
  REGULAR_LIMITED: "限时供应",
  TRIAL_LIMITED: "试供中",
  OFF_SHELF: "已下架",
};

export function priceLabel(cents: number) {
  return `¥${(cents / 100).toFixed(2)}`;
}

export function parsePrice(value: string, minimum = 1) {
  const normalized = value.trim();
  if (!/^\d+(\.\d{1,2})?$/.test(normalized)) {
    return null;
  }
  const [yuan, fraction = ""] = normalized.split(".");
  const cents = Number(yuan) * 100 + Number(fraction.padEnd(2, "0"));
  return cents >= minimum && cents <= 2147483647 ? cents : null;
}

// 试供状态由到期任务收尾，页面在任务执行前也要按上海时间判断区间。
export function supplyLabel(dish: Dish, time = Date.now()) {
  if (dish.supplyStatus === "TRIAL_LIMITED" && dish.limitedStartAt && dish.limitedEndAt) {
    const start = Date.parse(dish.limitedStartAt.replace(" ", "T") + "+08:00");
    const end = Date.parse(dish.limitedEndAt.replace(" ", "T") + "+08:00");
    if (time < start) return "试供未开始";
    if (time >= end) return "试供已结束";
  }
  return supplyLabels[dish.supplyStatus];
}
