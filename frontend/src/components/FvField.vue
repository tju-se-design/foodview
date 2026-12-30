<template>
  <view class="fv-ui-field">
    <view class="fv-ui-field__label-row">
      <text class="fv-ui-field__label">{{ label }}</text>
      <text v-if="required" class="fv-ui-field__required">*</text>
    </view>
    <view class="fv-ui-field__control">
      <slot />
    </view>
    <text v-if="error" class="fv-ui-field__error">{{ error }}</text>
    <text v-else-if="hint" class="fv-ui-field__hint">{{ hint }}</text>
  </view>
</template>

<script setup lang="ts">
defineProps<{ label: string; required?: boolean; hint?: string; error?: string }>();
</script>

<style>
.fv-ui-field {
  display: flex;
  flex-direction: column;
  margin-bottom: var(--fv-space-sm, 20rpx);
}

.fv-ui-field__label-row {
  display: flex;
  flex-direction: row;
  align-items: center;
  margin-bottom: var(--fv-space-xs, 12rpx);
}

.fv-ui-field__label {
  font-size: var(--fv-font-sm, 26rpx);
  font-weight: 600;
  color: var(--fv-text, #0f172a);
}

.fv-ui-field__required {
  margin-left: 6rpx;
  font-size: var(--fv-font-sm, 26rpx);
  color: var(--fv-danger, #b91c1c);
}

.fv-ui-field__control {
  display: flex;
  flex-direction: column;
}

.fv-ui-field__error {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-xs, 22rpx);
  color: var(--fv-danger, #b91c1c);
}

.fv-ui-field__hint {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-xs, 22rpx);
  color: var(--fv-text-muted, #64748b);
}
</style>
