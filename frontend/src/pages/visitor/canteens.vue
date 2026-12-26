<template>
  <view class="fv-catalog">
    <text class="fv-catalog-title">{{ detail?.canteen.name ?? "食堂概况" }}</text>
    <text v-if="loading" class="fv-muted">加载中…</text>
    <view v-else-if="error">
      <text class="fv-error">{{ error }}</text>
      <button class="fv-action" @click="load">重试</button>
    </view>
    <template v-else-if="detail">
      <view class="fv-card">
        <text class="fv-muted">位置 · {{ detail.canteen.location || "暂无" }}</text>
        <text class="fv-muted">开放时间 · {{ detail.canteen.openHours || "暂无" }}</text>
        <text class="fv-muted">价格区间 · {{ priceRange(detail.canteen) }}</text>
        <text v-if="detail.canteen.description" class="fv-muted">{{ detail.canteen.description }}</text>
        <button class="fv-primary" @click="findDishes">在本食堂搜菜</button>
      </view>
      <text class="fv-section-title">档口</text>
      <text v-if="!detail.stalls.length" class="fv-muted">暂无开放档口</text>
      <view v-for="stall in detail.stalls" :key="stall.id" class="fv-card">
        <text class="fv-label">{{ stall.name }}</text>
        <text class="fv-muted">{{ stall.floorLocation || "位置暂无" }} · {{ stall.openHours || "营业时间暂无" }}</text>
      </view>
      <text class="fv-section-title">菜品分布</text>
      <text v-if="!detail.categories.length" class="fv-muted">暂无在架菜品</text>
      <view v-else class="fv-card">
        <text v-for="item in detail.categories" :key="item.category" class="fv-muted">
          {{ item.category }} · {{ item.count }} 道
        </text>
        <text v-for="band in detail.priceBands" :key="band.minPriceCents" class="fv-muted">
          {{ priceLabel(band.minPriceCents) }}–{{ priceLabel(band.maxPriceCents) }} · {{ band.count }} 道
        </text>
      </view>
    </template>
    <template v-else>
      <text v-if="!canteens.length" class="fv-muted">暂无食堂信息</text>
      <view v-for="canteen in canteens" :key="canteen.id" class="fv-card">
        <text class="fv-label">{{ canteen.name }}{{ canteen.status === "CLOSED" ? "（暂停开放）" : "" }}</text>
        <text class="fv-muted">{{ canteen.location || "位置暂无" }} · {{ canteen.openHours || "开放时间暂无" }}</text>
        <text class="fv-muted">{{ priceRange(canteen) }} · {{ canteen.listedDishCount }} 道在架菜品</text>
        <button class="fv-action" @click="openCanteen(canteen.id)">查看{{ canteen.name }}</button>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { onLoad } from "@dcloudio/uni-app";
import { getCanteen, listCanteens, type Canteen, type CanteenDetail } from "@/api/shop";
import { priceLabel } from "@/utils/catalog";

const canteens = ref<Canteen[]>([]);
const detail = ref<CanteenDetail>();
const loading = ref(true);
const error = ref("");
let canteenId: number | undefined;

onLoad((options) => {
  canteenId = options?.id ? Number(options.id) : undefined;
  void load();
});

async function load() {
  loading.value = true;
  error.value = "";
  try {
    if (canteenId !== undefined) {
      detail.value = await getCanteen(canteenId);
    } else {
      canteens.value = await listCanteens();
    }
  } catch (cause) {
    error.value = (cause as Error).message;
  } finally {
    loading.value = false;
  }
}

function priceRange(canteen: Canteen) {
  if (canteen.minPriceCents === null || canteen.maxPriceCents === null) {
    return "暂无";
  }
  return `${priceLabel(canteen.minPriceCents)}–${priceLabel(canteen.maxPriceCents)}`;
}

function openCanteen(id: number) {
  uni.navigateTo({ url: `/pages/visitor/canteens?id=${id}` });
}

function findDishes() {
  uni.navigateTo({ url: `/pages/dish/search?canteenId=${canteenId}` });
}
</script>

<style src="@/styles/catalog.css"></style>
