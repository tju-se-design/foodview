<template>
  <view class="fv-ui-container fv-page">
    <view class="fv-page__header">
      <view class="fv-page__titles">
        <text class="fv-page__title">{{ title }}</text>
        <text v-if="subtitle" class="fv-page__subtitle">{{ subtitle }}</text>
      </view>
      <text v-if="showBack" class="fv-page__back" @click="handleBack">返回</text>
    </view>
    <view class="fv-page__body">
      <slot />
    </view>
  </view>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{ title: string; subtitle?: string; showBack?: boolean }>(),
  { showBack: false },
);

function handleBack() {
  uni.navigateBack();
}
</script>

<style>
.fv-page__header {
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--fv-space-md, 28rpx);
}

.fv-page__titles {
  display: flex;
  flex-direction: column;
}

.fv-page__title {
  font-size: var(--fv-font-xl, 40rpx);
  font-weight: 700;
  color: var(--fv-primary, #0f172a);
}

.fv-page__subtitle {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-sm, 26rpx);
  color: var(--fv-text-muted, #64748b);
}

.fv-page__back {
  padding: var(--fv-space-xs, 12rpx) var(--fv-space-sm, 20rpx);
  font-size: var(--fv-font-sm, 26rpx);
  color: var(--fv-accent, #2563eb);
}

.fv-page__body {
  display: flex;
  flex-direction: column;
}
</style>
