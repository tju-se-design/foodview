<template>
  <view class="fv-ui-field">
    <view class="fv-ui-field__label-row">
      <!-- #ifdef H5 -->
      <label
        v-if="controlId"
        :id="labelId"
        :for="controlId"
        class="fv-ui-field__label"
      >{{ label }}</label>
      <text v-else class="fv-ui-field__label">{{ label }}</text>
      <!-- #endif -->
      <!-- #ifndef H5 -->
      <text :id="labelId" class="fv-ui-field__label">{{ label }}</text>
      <!-- #endif -->
      <text v-if="required" class="fv-ui-field__required" aria-hidden="true">*</text>
    </view>
    <view class="fv-ui-field__control">
      <slot
        :control-id="controlId"
        :label-id="labelId"
        :described-by="describedBy"
        :required="required"
        :invalid="Boolean(error)"
      />
    </view>
    <text
      v-if="error"
      :id="errorId"
      role="alert"
      class="fv-ui-field__error"
    >{{ error }}</text>
    <text v-else-if="hint" :id="hintId" class="fv-ui-field__hint">{{ hint }}</text>
  </view>
</template>

<script setup lang="ts">
import { computed } from "vue";

// Pass controlId to bind the label, required state and error/hint text to
// the actual input via id / aria-labelledby / aria-describedby.
const props = defineProps<{
  label: string;
  required?: boolean;
  hint?: string;
  error?: string;
  controlId?: string;
}>();

const labelId = computed(() => (props.controlId ? `${props.controlId}-label` : undefined));
const hintId = computed(() =>
  props.controlId && props.hint ? `${props.controlId}-hint` : undefined,
);
const errorId = computed(() =>
  props.controlId && props.error ? `${props.controlId}-error` : undefined,
);
const describedBy = computed(() => errorId.value ?? hintId.value);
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
