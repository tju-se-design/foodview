<template>
  <FvPage title="食堂" subtitle="浏览食堂与在架菜品" :show-back="false">
    <button class="fv-tab-search" @click="searchDishes">按菜名搜索</button>
    <text v-if="loading" class="fv-tab-muted">加载中…</text>
    <view v-else-if="error">
      <text class="fv-tab-error">{{ error }}</text>
      <button class="fv-tab-action" @click="load">重试</button>
    </view>
    <FvEmpty v-else-if="!canteens.length" title="暂无食堂信息" />
    <FvCard
      v-for="canteen in canteens"
      v-else
      :key="canteen.id"
      :title="canteen.name + (canteen.status === 'CLOSED' ? '（暂停开放）' : '')"
      :subtitle="priceRange(canteen)"
    >
      <text class="fv-tab-muted">{{ canteen.location || "位置暂无" }} · {{ canteen.openHours || "开放时间暂无" }}</text>
      <text class="fv-tab-muted">{{ canteen.listedDishCount }} 道在架菜品</text>
      <template #footer>
        <button class="fv-tab-action" @click="openCanteen(canteen.id)">查看档口与菜品</button>
      </template>
    </FvCard>
  </FvPage>
</template>

<script setup lang="ts">
import { onShow } from "@dcloudio/uni-app";
import { ref } from "vue";
import FvPage from "@/components/FvPage.vue";
import FvCard from "@/components/FvCard.vue";
import FvEmpty from "@/components/FvEmpty.vue";
import { listCanteens, type Canteen } from "@/api/shop";
import { priceLabel } from "@/utils/catalog";

const canteens = ref<Canteen[]>([]);
const loading = ref(true);
const error = ref("");

onShow(() => {
  void load();
});

async function load() {
  loading.value = true;
  error.value = "";
  try {
    canteens.value = await listCanteens();
  } catch (cause) {
    error.value = (cause as Error).message;
  } finally {
    loading.value = false;
  }
}

function priceRange(canteen: Canteen) {
  if (canteen.minPriceCents === null || canteen.maxPriceCents === null) {
    return "价格区间暂无";
  }
  return `${priceLabel(canteen.minPriceCents)}–${priceLabel(canteen.maxPriceCents)}`;
}

function searchDishes() {
  uni.navigateTo({ url: "/pages/dish/search" });
}

function openCanteen(id: number) {
  uni.navigateTo({ url: `/pages/visitor/canteens?id=${id}` });
}
</script>

<style>
.fv-tab-search {
  margin-bottom: var(--fv-space-sm, 20rpx);
  font-size: var(--fv-font-sm, 26rpx);
}

.fv-tab-muted {
  display: block;
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-sm, 26rpx);
  color: var(--fv-text-muted, #64748b);
}

.fv-tab-error {
  display: block;
  margin-bottom: var(--fv-space-sm, 20rpx);
  font-size: var(--fv-font-sm, 26rpx);
  color: var(--fv-danger, #b91c1c);
}

.fv-tab-action {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-sm, 26rpx);
}
</style>
