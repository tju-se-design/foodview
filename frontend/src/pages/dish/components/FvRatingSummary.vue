<template>
  <view v-if="ratings.length" class="fv-ratings">
    <text v-if="title" class="fv-rating-title">{{ title }}</text>
    <view class="fv-rating-list">
      <text v-for="rating in ratings" :key="rating.label">{{ rating.label }} {{ rating.score }}</text>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { DishScores } from "@/api/dish";

const props = defineProps<{ scores: DishScores; title?: string }>();
const dimensions = [
  ["taste", "口味"],
  ["price", "价格"],
  ["portion", "分量"],
  ["supply", "供应"],
  ["hygiene", "卫生"],
] as const;

const ratings = computed(() => dimensions.flatMap(([key, label]) => {
  const score = props.scores[key];
  return Number.isFinite(score) && score >= 1 && score <= 5
    ? [{ label, score: Number.isInteger(score) ? String(score) : score.toFixed(1) }]
    : [];
}));
</script>

<style scoped>
.fv-ratings {
  margin: 16rpx 0;
  color: #425e56;
  font-size: 25rpx;
}

.fv-rating-title {
  display: block;
  margin-bottom: 8rpx;
  font-weight: 600;
}

.fv-rating-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx 18rpx;
}
</style>
