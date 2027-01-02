<template>
  <view class="fv-catalog">
    <text class="fv-catalog-title">{{ dish?.dishName ?? "菜品详情" }}</text>
    <text v-if="loading" class="fv-muted">加载中…</text>
    <view v-else-if="error">
      <text class="fv-error">{{ error }}</text>
      <button class="fv-action" @click="load">重新加载</button>
    </view>
    <template v-else-if="dish">
      <view class="fv-card">
        <view class="fv-row">
          <text class="fv-price">{{ priceLabel(dish.priceCents) }}</text>
          <text class="fv-label">{{ supplyLabel(dish) }}</text>
        </view>
        <text class="fv-muted">{{ dish.canteenName }} · {{ dish.stallName }}</text>
        <text v-if="dish.floorLocation" class="fv-muted">{{ dish.floorLocation }}</text>
        <text class="fv-muted">品类 · {{ dish.category }}</text>
        <text v-if="dish.limitedStartAt && dish.limitedEndAt" class="fv-muted">
          {{ dish.limitedStartAt }} 至 {{ dish.limitedEndAt }}
        </text>
        <text v-if="dish.description" class="fv-muted">{{ dish.description }}</text>
        <FvRatingSummary v-if="dish.avgScores" title="菜品档案评分" :scores="dish.avgScores" />
        <text v-else class="fv-muted">菜品档案暂无评分</text>
        <button v-if="!auth.isLoggedIn || auth.role === 'STUDENT'" class="fv-primary" @click="openReview">去评价</button>
        <text v-else class="fv-muted">仅学生账号可提交评价</text>
        <button v-if="auth.role === 'STUDENT'" class="fv-action" @click="openFeedback">我的反馈</button>
        <button class="fv-action" @click="openCanteen">查看食堂</button>
      </view>
      <FvCard>
        <navigator v-if="auth.role === 'STUDENT' && dish.supplyStatus === 'TRIAL_LIMITED'"
          class="fv-action" :url="'/pages/trials/index?id=' + dish.stallDishId">
          查看试供与提交反馈
        </navigator>
        <FvWantVote :archive-id="dish.dishArchiveId" />
      </FvCard>
      <text class="fv-section-title">本档口公开评价</text>
      <view v-for="(review, index) in reviews" :key="index" class="fv-card">
        <text class="fv-label">{{ review.authorNickname }}{{ review.isEdited ? " · 已编辑" : "" }}</text>
        <FvRatingSummary :scores="reviewScores(review)" />
        <text v-if="review.content" class="fv-muted">{{ review.content }}</text>
      </view>
      <text v-if="reviewsLoading" class="fv-muted">正在加载评价…</text>
      <view v-else-if="reviewsError">
        <text class="fv-error">{{ reviewsError }}</text>
        <button class="fv-action" @click="loadReviews(reviewsPage + 1)">重试加载评价</button>
      </view>
      <text v-else-if="reviewsPage && !reviews.length" class="fv-muted">本档口暂无公开评价</text>
      <button v-else-if="reviews.length < reviewsTotal" class="fv-action" @click="loadReviews(reviewsPage + 1)">
        加载更多评价
      </button>
    </template>
  </view>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { onLoad, onShow, onUnload } from "@dcloudio/uni-app";
import { getDish, listPublicDishReviews, type Dish, type DishScores, type PublicDishReview } from "@/api/dish";
import { ApiError } from "@/request";
import { useAuthStore } from "@/stores/auth";
import FvCard from "@/components/FvCard.vue";
import FvWantVote from "@/components/FvWantVote.vue";
import FvRatingSummary from "./components/FvRatingSummary.vue";
import { priceLabel, supplyLabel } from "@/utils/catalog";

const auth = useAuthStore();
const dish = ref<Dish>();
const loading = ref(true);
const error = ref("");
const reviews = ref<PublicDishReview[]>([]);
const reviewsPage = ref(0);
const reviewsTotal = ref(0);
const reviewsLoading = ref(false);
const reviewsError = ref("");
let id = 0;
let generation = 0;

onLoad((options) => { id = Number(options?.id); });
onShow(() => { void load(); });
onUnload(() => { generation += 1; });

async function load() {
  const current = ++generation;
  loading.value = true;
  error.value = "";
  reviews.value = [];
  reviewsPage.value = 0;
  reviewsTotal.value = 0;
  reviewsLoading.value = false;
  reviewsError.value = "";
  try {
    if (!Number.isSafeInteger(id) || id <= 0) throw new Error("无效的菜品编号");
    const result = await getDish(id);
    if (current !== generation) return;
    dish.value = result;
    void loadReviews(1);
  } catch (cause) {
    if (current === generation) {
      dish.value = undefined;
      error.value = (cause as Error).message;
    }
  } finally {
    if (current === generation) loading.value = false;
  }
}

async function loadReviews(page: number) {
  if (reviewsLoading.value || !dish.value) {
    return;
  }
  const current = generation;
  reviewsError.value = "";
  reviewsLoading.value = true;
  try {
    const result = await listPublicDishReviews(id, page);
    if (current !== generation) return;
    reviews.value = page === 1 ? result.records : [...reviews.value, ...result.records];
    reviewsPage.value = result.page;
    reviewsTotal.value = result.total;
  } catch (cause) {
    if (current !== generation) return;
    if (cause instanceof ApiError && cause.code === 2003) {
      dish.value = undefined;
      error.value = "菜品不存在或已下架";
    } else {
      reviewsError.value = "暂时无法加载公开评价";
    }
  } finally {
    if (current === generation) reviewsLoading.value = false;
  }
}

function openReview() {
  uni.navigateTo({ url: `/pages/feedback/review?id=${id}` });
}

function openFeedback() {
  uni.navigateTo({ url: "/pages/feedback/mine" });
}

function reviewScores(review: PublicDishReview): DishScores {
  return {
    taste: review.tasteScore,
    price: review.priceScore,
    portion: review.portionScore,
    supply: review.supplyScore,
    hygiene: review.hygieneScore,
  };
}

function openCanteen() {
  if (dish.value) {
    uni.navigateTo({ url: `/pages/visitor/canteens?id=${dish.value.canteenId}` });
  }
}
</script>

<style src="@/styles/catalog.css"></style>
