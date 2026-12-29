<template>
  <view class="fv-catalog">
    <text class="fv-catalog-title">我的反馈</text>
    <view v-if="!auth.isLoggedIn" class="fv-card">
      <text class="fv-muted">登录学生账号后可查看本人提交的问题反馈。</text>
      <button class="fv-primary" @click="goLogin">去登录</button>
    </view>
    <text v-else-if="auth.role !== 'STUDENT'" class="fv-error">此页仅供学生查看自己的反馈</text>
    <template v-else>
      <text class="fv-muted">这里仅展示勾选问题类型后生成的工单；菜品下架不影响查看。</text>
      <text class="fv-label">按状态筛选</text>
      <picker :range="statusLabels" :value="statusIndex" @change="changeStatus">
        <view class="fv-field">{{ statusOptions[statusIndex].label }}</view>
      </picker>
      <button class="fv-action" :disabled="loading" @click="loadPage(1)">刷新反馈</button>
      <view v-for="ticket in records" :key="ticket.ticketId" class="fv-card">
        <view class="fv-row">
          <text class="fv-section-title">{{ ticket.dishName || '历史菜品' }}</text>
          <text class="fv-label">{{ ticketStatusLabels[ticket.status] }}</text>
        </view>
        <text class="fv-muted">{{ ticket.canteenName || '历史食堂' }} · {{ ticket.stallName || '历史档口' }}</text>
        <text class="fv-muted">工单 #{{ ticket.ticketId }} · {{ ticket.submittedAt }}</text>
        <text class="fv-muted">问题：{{ problemLabels(ticket.problemTypes) }}</text>
      </view>
      <text v-if="loading" class="fv-muted" aria-live="polite">正在加载反馈…</text>
      <view v-else-if="error">
        <text class="fv-error" role="alert">{{ error }}</text>
        <button class="fv-action" @click="loadPage(failedPage)">重试加载反馈</button>
      </view>
      <text v-else-if="!records.length" class="fv-muted">{{ statusIndex ? '暂无该状态的反馈' : '暂无问题反馈' }}</text>
      <button v-else-if="records.length < total" class="fv-action" @click="loadPage(page + 1)">加载更多反馈</button>
      <text v-else class="fv-muted">已显示全部 {{ total }} 条反馈</text>
    </template>
  </view>
</template>

<script setup lang="ts">
import { ref, watch } from "vue";
import { onShow, onUnload } from "@dcloudio/uni-app";
import { listMyFeedback, problemOptions, ticketStatusLabels, type FeedbackTicket, type ProblemType, type TicketStatus } from "@/api/feedback";
import { useAuthStore } from "@/stores/auth";

const auth = useAuthStore();
const statusOptions: { label: string; value?: TicketStatus }[] = [
  { label: "全部状态" },
  ...Object.entries(ticketStatusLabels).map(([value, label]) => ({ value: value as TicketStatus, label })),
];
const statusLabels = statusOptions.map((item) => item.label);
const statusIndex = ref(0);
const records = ref<FeedbackTicket[]>([]);
const total = ref(0);
const page = ref(0);
const failedPage = ref(1);
const loading = ref(false);
const error = ref("");
let sequence = 0;

function reset() {
  sequence += 1;
  records.value = [];
  total.value = 0;
  page.value = 0;
  failedPage.value = 1;
  loading.value = false;
  error.value = "";
}

watch(() => auth.token, () => { reset(); statusIndex.value = 0; }, { flush: "sync" });
onShow(() => { void loadPage(1); });
onUnload(() => { sequence += 1; });

async function loadPage(next: number) {
  if (!auth.isLoggedIn || auth.role !== "STUDENT") {
    reset();
    return;
  }
  if (loading.value && next !== 1) return;
  const current = ++sequence;
  const token = auth.token;
  loading.value = true;
  error.value = "";
  failedPage.value = next;
  if (next === 1) { records.value = []; total.value = 0; page.value = 0; }
  try {
    const result = await listMyFeedback(next, statusOptions[statusIndex.value].value);
    if (current !== sequence || token !== auth.token) return;
    const existing = new Set(records.value.map((item) => item.ticketId));
    records.value = [...records.value, ...result.records.filter((item) => !existing.has(item.ticketId))];
    total.value = result.total;
    page.value = result.page;
  } catch (cause) {
    if (current === sequence && token === auth.token) error.value = (cause as Error).message;
  } finally {
    if (current === sequence) loading.value = false;
  }
}

function changeStatus(event: { detail: { value: unknown } }) {
  const next = Number(event.detail.value);
  if (!Number.isInteger(next) || next < 0 || next >= statusOptions.length) return;
  statusIndex.value = next;
  void loadPage(1);
}

function problemLabels(types: ProblemType[]) {
  return types.map((type) => problemOptions.find((option) => option.value === type)?.label ?? type).join("、");
}

function goLogin() {
  uni.navigateTo({ url: "/pages/account/login" });
}
</script>

<style src="@/styles/catalog.css"></style>
