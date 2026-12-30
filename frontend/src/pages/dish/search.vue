<template>
  <view class="fv-catalog">
    <text class="fv-catalog-title">按菜名搜索</text>
    <input v-model="keyword" maxlength="64" class="fv-field" placeholder="输入菜名" confirm-type="search"
      @confirm="startSearch" />
    <view class="fv-card">
      <text class="fv-label">价格区间（元，选填）</text>
      <view class="fv-row fv-price-range">
        <input v-model="minPrice" class="fv-field" type="digit" placeholder="最低价" />
        <input v-model="maxPrice" class="fv-field" type="digit" placeholder="最高价" />
      </view>
      <text class="fv-label">排序</text>
      <picker :range="sortLabels" :value="sortIndex" :disabled="loading" @change="changeSort">
        <view class="fv-field">{{ sortLabels[sortIndex] }}</view>
      </picker>
    </view>
    <button class="fv-primary" :disabled="loading" @click="startSearch">搜索</button>
    <text v-if="error" class="fv-error">{{ error }}</text>
    <view v-if="scoresError">
      <text class="fv-error" role="alert">{{ scoresError }}</text>
      <button class="fv-action" @click="refreshScores">重试同步评分</button>
    </view>
    <text v-if="loading" class="fv-muted">搜索中…</text>
    <text v-else-if="searched && !results.length" class="fv-muted">未找到菜品，可以调整价格区间或试试更短的菜名关键词。</text>
    <view v-if="suggestions.length" class="fv-card">
      <text class="fv-label">相近菜名</text>
      <button v-for="name in suggestions" :key="name" class="fv-action" :disabled="loading" @click="searchSuggestion(name)">
        {{ name }}
      </button>
    </view>
    <view v-for="dish in results" :key="dish.stallDishId" class="fv-card">
      <view class="fv-row">
        <text class="fv-label">{{ dish.dishName }}</text>
        <text class="fv-price">{{ priceLabel(dish.priceCents) }}</text>
      </view>
      <text class="fv-muted">{{ dish.canteenName }} · {{ dish.stallName }} · {{ supplyLabels[dish.supplyStatus] }}</text>
      <text v-if="dish.floorLocation" class="fv-muted">{{ dish.floorLocation }}</text>
      <FvRatingSummary v-if="dish.avgScores" title="菜品档案评分" :scores="dish.avgScores" />
      <button class="fv-action" @click="openDish(dish.stallDishId)">查看这份菜品</button>
    </view>
    <button v-if="results.length < total" class="fv-action" :disabled="loading" @click="loadPage(page + 1)">加载更多</button>
  </view>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { onHide, onLoad, onShow, onUnload } from "@dcloudio/uni-app";
import { getDish, searchDishes, type Dish, type DishScores, type DishSearch } from "@/api/dish";
import { parsePrice, priceLabel, supplyLabels } from "@/utils/catalog";
import FvRatingSummary from "./components/FvRatingSummary.vue";

const keyword = ref("");
const minPrice = ref("");
const maxPrice = ref("");
const sortIndex = ref(0);
const sortLabels = ["按相关度", "价格从低到高"];
const results = ref<Dish[]>([]);
const suggestions = ref<string[]>([]);
const total = ref(0);
const page = ref(1);
const loading = ref(false);
const searched = ref(false);
const error = ref("");
const scoresError = ref("");
const scoreChanges = new Map<number, { stallDishId: number; revision: number; loading: boolean }>();
const refreshedScores = new Map<number, { revision: number; scores: DishScores | null }>();
const cardScoreRevisions = new Map<number, number>();
let scoreRevision = 0;
let visible = false;
let unloaded = false;
let canteenId: number | undefined;
let submittedFilters: DishSearch | undefined;

onLoad((options) => {
  canteenId = options?.canteenId ? Number(options.canteenId) : undefined;
  uni.$on("foodview:review-created", reviewCreated);
});
onShow(() => { visible = true; void refreshScores(); });
onHide(() => { visible = false; });
onUnload(() => {
  unloaded = true;
  scoreChanges.clear();
  uni.$off("foodview:review-created", reviewCreated);
});

function reviewCreated(change: { dishArchiveId: number; stallDishId: number }) {
  scoreChanges.set(change.dishArchiveId, { stallDishId: change.stallDishId, revision: ++scoreRevision, loading: false });
  if (visible) void refreshScores();
}

async function refreshScores() {
  scoresError.value = "";
  await Promise.all([...scoreChanges].map(async ([archiveId, change]) => {
    if (change.loading) return;
    change.loading = true;
    try {
      const dish = await getDish(change.stallDishId);
      if (unloaded || scoreChanges.get(archiveId) !== change) return;
      const scores = dish.avgScores ?? null;
      refreshedScores.set(archiveId, { revision: change.revision, scores });
      results.value = results.value.map((item) => {
        if (item.dishArchiveId !== archiveId || (cardScoreRevisions.get(item.stallDishId) ?? 0) >= change.revision) return item;
        cardScoreRevisions.set(item.stallDishId, change.revision);
        return { ...item, avgScores: scores };
      });
      scoreChanges.delete(archiveId);
    } catch {
      if (!unloaded && scoreChanges.get(archiveId) === change) scoresError.value = "评分暂未同步，原搜索结果已保留";
    } finally {
      change.loading = false;
    }
  }));
  if (!unloaded && !scoreChanges.size) scoresError.value = "";
}

function startSearch() {
  if (loading.value) {
    return;
  }
  const name = keyword.value.trim();
  if (!name) {
    error.value = "请输入菜名关键词";
    return;
  }
  const min = minPrice.value.trim() ? parsePrice(minPrice.value, 0) : undefined;
  const max = maxPrice.value.trim() ? parsePrice(maxPrice.value, 0) : undefined;
  if (min === null || max === null) {
    error.value = "请输入有效价格，最多保留两位小数";
    return;
  }
  if (min !== undefined && max !== undefined && min > max) {
    error.value = "最低价格不能高于最高价格";
    return;
  }
  scoreChanges.clear();
  refreshedScores.clear();
  cardScoreRevisions.clear();
  scoresError.value = "";
  submittedFilters = {
    keyword: name,
    ...(canteenId ? { canteenId } : {}),
    ...(min !== undefined ? { minPriceCents: min } : {}),
    ...(max !== undefined ? { maxPriceCents: max } : {}),
    sort: sortIndex.value === 1 ? "PRICE_ASC" : "RELEVANCE",
  };
  results.value = [];
  total.value = 0;
  suggestions.value = [];
  searched.value = false;
  void loadPage(1);
}

async function loadPage(next: number) {
  const filters = submittedFilters;
  if (loading.value || !filters) {
    return;
  }
  error.value = "";
  loading.value = true;
  const revision = scoreRevision;
  try {
    const result = await searchDishes(filters, next);
    if (unloaded) return;
    const records = result.records.map((dish) => {
      const refreshed = refreshedScores.get(dish.dishArchiveId);
      // 只覆盖评价成功前已发出的旧请求，不覆盖后续搜索返回的新评分。
      if (refreshed && refreshed.revision > revision) {
        cardScoreRevisions.set(dish.stallDishId, refreshed.revision);
        return { ...dish, avgScores: refreshed.scores };
      }
      cardScoreRevisions.set(dish.stallDishId, revision);
      return dish;
    });
    results.value = [...results.value, ...records];
    total.value = result.total;
    page.value = result.page;
    searched.value = true;
    if (next === 1 && result.total === 0) {
      const chars = Array.from(filters.keyword);
      if (chars.length > 1) {
        const shorter = { ...filters, keyword: chars.slice(0, -1).join("") };
        const similar = await searchDishes(shorter, 1).catch(() => undefined);
        if (unloaded) return;
        suggestions.value = [...new Set(similar?.records.map((dish) => dish.dishName))].slice(0, 5);
      }
    }
  } catch (cause) {
    if (!unloaded) error.value = (cause as Error).message;
  } finally {
    if (!unloaded) loading.value = false;
  }
}

function changeSort(event: { detail: { value: unknown } }) {
  sortIndex.value = Number(event.detail.value);
}

function searchSuggestion(name: string) {
  keyword.value = name;
  startSearch();
}

function openDish(id: number) {
  uni.navigateTo({ url: `/pages/dish/detail?id=${id}` });
}
</script>

<style src="@/styles/catalog.css"></style>

<style scoped>
.fv-price-range .fv-field {
  flex: 1;
  min-width: 0;
}
</style>
