<template>
  <view class="fv-ui-card">
    <view v-if="title || subtitle" class="fv-ui-card__header">
      <text v-if="title" class="fv-ui-card__title">{{ title }}</text>
      <text v-if="subtitle" class="fv-ui-card__subtitle">{{ subtitle }}</text>
    </view>
    <view class="fv-ui-card__content">
      <slot />
    </view>
    <view v-if="$slots.footer" class="fv-ui-card__footer">
      <slot name="footer" />
    </view>
  </view>
</template>

<script setup lang="ts">
defineProps<{ title?: string; subtitle?: string }>();
</script>

<style>
.fv-ui-card {
  box-sizing: border-box;
  width: 100%;
  margin-bottom: var(--fv-space-sm, 20rpx);
  padding: var(--fv-space-md, 28rpx);
  background-color: var(--fv-surface, #ffffff);
  border: 2rpx solid var(--fv-border, #cbd5e1);
  border-radius: var(--fv-radius, 12rpx);
}

.fv-ui-card__header {
  display: flex;
  flex-direction: column;
  margin-bottom: var(--fv-space-sm, 20rpx);
}

.fv-ui-card__title {
  font-size: var(--fv-font-lg, 34rpx);
  font-weight: 600;
  color: var(--fv-text, #0f172a);
}

.fv-ui-card__subtitle {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-xs, 22rpx);
  color: var(--fv-text-muted, #64748b);
}

.fv-ui-card__content {
  display: flex;
  flex-direction: column;
}

.fv-ui-card__footer {
  display: flex;
  flex-direction: row;
  justify-content: flex-end;
  margin-top: var(--fv-space-sm, 20rpx);
}
</style>
