<template>
  <view class="want-vote">
    <view v-if="state" class="count">
      <text>{{ state.wantVoteCount }} 人想尝</text>
      <text class="hint">同一菜品各档口合计</text>
    </view>
    <text v-else>{{ failed ? "票数加载失败" : "正在加载票数…" }}</text>
    <button v-if="failed" size="mini" @click="refresh">重试</button>
    <button v-else-if="!auth.isLoggedIn" size="mini" @click="login">登录后投票</button>
    <button v-else-if="auth.role === 'STUDENT'" size="mini" :class="{ voted: state?.voted }" :disabled="busy || !state" @click="toggle">
      {{ state?.voted ? "撤销想尝" : "想尝" }}
    </button>
  </view>
</template>

<script setup lang="ts">
import { ref, watch } from "vue";
import { useAuthStore } from "@/stores/auth";
import { wantVote, type WantVote } from "@/api/wantVote";
import { ApiError } from "@/request";

const props = defineProps<{ archiveId: number }>();
const auth = useAuthStore();
const state = ref<WantVote>();
const busy = ref(false);
const failed = ref(false);
let sequence = 0;

function login() {
  uni.navigateTo({ url: "/pages/account/login" });
}

function refresh() {
  state.value = undefined;
  return load("GET");
}

function toggle() {
  if (busy.value || !state.value || !auth.isLoggedIn || auth.role !== "STUDENT") return;
  return load(state.value.voted ? "DELETE" : "PUT");
}

async function load(method: "GET" | "PUT" | "DELETE") {
  const current = ++sequence;
  busy.value = true;
  failed.value = false;
  try {
    const result = await wantVote(props.archiveId, method);
    if (current === sequence) state.value = result;
  } catch (error) {
    if (current !== sequence) return;
    // 其他端已投票或撤票，重新读取服务端结果，不在本地增减票数。
    if (method !== "GET" && error instanceof ApiError && [4001, 404].includes(error.code)) {
      await refresh();
      return;
    }
    if (method !== "GET") uni.showToast({ title: "操作未确认，请刷新票数", icon: "none" });
    state.value = undefined;
    failed.value = true;
  } finally {
    if (current === sequence) busy.value = false;
  }
}

watch([() => props.archiveId, () => auth.token], refresh, { immediate: true, flush: "sync" });
</script>

<style scoped>
.want-vote {
  display: flex;
  flex-wrap: wrap;
  gap: var(--fv-space-xs, 12rpx);
  align-items: center;
  justify-content: space-between;
  font-size: var(--fv-font-base, 28rpx);
}
.count {
  display: flex;
  flex-direction: column;
  font-weight: 600;
  color: var(--fv-text, #0f172a);
}
.hint {
  font-weight: 400;
  font-size: var(--fv-font-xs, 22rpx);
  color: var(--fv-text-secondary, #475569);
}
.want-vote button {
  margin: 0;
  border-radius: var(--fv-radius, 12rpx);
  background: var(--fv-accent, #2563eb);
  color: var(--fv-surface, #fff);
}
.want-vote button.voted {
  background: var(--fv-bg, #f8fafc);
  color: var(--fv-primary, #0f172a);
}
.want-vote button[disabled] {
  opacity: 0.6;
}
</style>
