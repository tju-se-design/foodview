<template>
  <view class="fv-empty">
    <view class="fv-empty__mark">○</view>
    <text class="fv-empty__title">{{ title }}</text>
    <text v-if="description" class="fv-empty__description">{{ description }}</text>
  </view>
</template>

<script setup lang="ts">
withDefaults(defineProps<{ title?: string; description?: string }>(), { title: "暂无数据" });
</script>

<style>
.fv-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: var(--fv-space-lg, 40rpx) var(--fv-space-md, 28rpx);
}

.fv-empty__mark {
  font-size: 56rpx;
  color: var(--fv-border, #cbd5e1);
}

.fv-empty__title {
  margin-top: var(--fv-space-sm, 20rpx);
  font-size: var(--fv-font-base, 28rpx);
  color: var(--fv-text-secondary, #475569);
}

.fv-empty__description {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-xs, 22rpx);
  color: var(--fv-text-muted, #64748b);
  text-align: center;
}
</style>
