<template>
  <view class="page">
    <view class="card">
      <text class="title">内部账号分配（平台运营）</text>
      <text class="subtitle">仅平台运营可创建或停用内部账号，不支持自注册</text>

      <view v-if="authStore.role !== 'OPERATOR'" class="warn">
        <text>当前账号角色为 {{ authStore.role }}，无权访问内部账号管理。</text>
      </view>

      <view v-else class="form">
        <input v-model="form.username" class="input" placeholder="用户名（3~64位）" />
        <input v-model="form.nickname" class="input" placeholder="显示昵称" />

        <picker :range="roleLabels" :value="roleIndex" @change="onRoleChange">
          <view class="picker">角色：{{ roleLabels[roleIndex] }}</view>
        </picker>

        <input
          v-if="selectedRole === 'STALL_STAFF' || selectedRole === 'CANTEEN_ADMIN'"
          v-model="canteenIdText"
          class="input"
          type="number"
          placeholder="绑定食堂 ID（必填）"
        />
        <input
          v-if="selectedRole === 'STALL_STAFF'"
          v-model="stallIdText"
          class="input"
          type="number"
          placeholder="绑定档口 ID（必填）"
        />

        <button class="btn-primary" :loading="submitting" @click="handleCreate">创建内部账号</button>

        <view v-if="lastCreated" class="result-box">
          <text class="result-title">已创建账号 #{{ lastCreated.id }}（{{ lastCreated.username }}）</text>
          <text class="result-meta">角色：{{ lastCreated.role }} · 状态：{{ lastCreated.status }}</text>
          <button class="btn-danger" size="mini" @click="toggleStatus">
            {{ lastCreated.status === "ACTIVE" ? "立即停用账号" : "重新启用账号" }}
          </button>
        </view>

        <view class="status-section">
          <text class="section-subtitle">按账号 ID 启停已有账号</text>
          <input v-model="manageAccountIdText" class="input" type="number" placeholder="目标账号 ID（正整数）" />
          <view class="status-actions">
            <button class="btn-danger" size="mini" :disabled="statusUpdating" @click="handleManageStatus('DISABLED')">
              停用该账号
            </button>
            <button class="btn-secondary" size="mini" :disabled="statusUpdating" @click="handleManageStatus('ACTIVE')">
              重新启用
            </button>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { onShow, onHide, onUnload } from "@dcloudio/uni-app";
import { createInternalAccount, updateAccountStatus } from "@/api/adminAccount";
import type { AccountInfo, AccountRole } from "@/api/auth";
import { useAuthStore } from "@/stores/auth";

type InternalRole = Exclude<AccountRole, "STUDENT">;

const authStore = useAuthStore();
let pageVisible = true;
onShow(() => { pageVisible = true; });
onHide(() => { pageVisible = false; });
onUnload(() => { pageVisible = false; });
const roleValues: InternalRole[] = ["STALL_STAFF", "CANTEEN_ADMIN", "SCHOOL_ADMIN", "OPERATOR"];
const roleLabels = ["档口员工", "食堂管理员", "校方管理员", "平台运营"];
const roleIndex = ref(0);
const selectedRole = computed<InternalRole>(() => roleValues[roleIndex.value]);

const form = reactive({
  username: "",
  nickname: "",
});
const canteenIdText = ref("");
const stallIdText = ref("");
const manageAccountIdText = ref("");
const submitting = ref(false);
const statusUpdating = ref(false);
const lastCreated = ref<AccountInfo | null>(null);

watch(
  () => authStore.token,
  () => {
    lastCreated.value = null;
  },
);

function parsePositiveInt(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed) {
    return null;
  }
  const value = Number(trimmed);
  return Number.isInteger(value) && value > 0 ? value : Number.NaN;
}

function onRoleChange(event: { detail: { value: string | number } }) {
  roleIndex.value = Number(event.detail.value);
}

async function handleCreate() {
  if (submitting.value) return;
  const requestToken = authStore.token;
  const needCanteen = selectedRole.value === "STALL_STAFF" || selectedRole.value === "CANTEEN_ADMIN";
  const needStall = selectedRole.value === "STALL_STAFF";
  const canteenId = needCanteen ? parsePositiveInt(canteenIdText.value) : null;
  const stallId = needStall ? parsePositiveInt(stallIdText.value) : null;
  if (needCanteen && (!canteenId || Number.isNaN(canteenId))) {
    uni.showToast({ title: "请填写有效的正整数食堂 ID", icon: "none" });
    return;
  }
  if (needStall && (!stallId || Number.isNaN(stallId))) {
    uni.showToast({ title: "请填写有效的正整数档口 ID", icon: "none" });
    return;
  }

  submitting.value = true;
  try {
    const { initialPassword, ...created } = await createInternalAccount({
      username: form.username.trim(),
      nickname: form.nickname.trim(),
      role: selectedRole.value,
      boundCanteenId: canteenId,
      boundStallId: stallId,
    });
    if (!pageVisible || requestToken !== authStore.token) return;
    lastCreated.value = created;
    uni.showModal({
      title: "初始密码仅显示一次",
      content: "账号 " + created.username + " 的初始密码为 " + initialPassword + "。请安全交付本人并提醒其首次登录改密。",
      showCancel: false,
      confirmText: "我已记录",
    });
  } catch (err) {
    if (requestToken === authStore.token) {
      uni.showToast({ title: (err as Error).message || "创建失败", icon: "none" });
    }
  } finally {
    submitting.value = false;
  }
}

async function handleManageStatus(targetStatus: "ACTIVE" | "DISABLED") {
  if (statusUpdating.value) return;
  const requestToken = authStore.token;
  const accountId = parsePositiveInt(manageAccountIdText.value);
  if (!accountId || Number.isNaN(accountId)) {
    uni.showToast({ title: "请填写有效的正整数账号 ID", icon: "none" });
    return;
  }
  statusUpdating.value = true;
  try {
    const updated = await updateAccountStatus(accountId, targetStatus);
    if (requestToken !== authStore.token) return;
    if (lastCreated.value && lastCreated.value.id === updated.id) {
      lastCreated.value = updated;
    }
    uni.showToast({ title: `账号 #${updated.id} 已切换为 ${updated.status}`, icon: "success" });
  } catch (err) {
    if (requestToken === authStore.token) {
      uni.showToast({ title: (err as Error).message || "操作失败", icon: "none" });
    }
  } finally {
    statusUpdating.value = false;
  }
}

async function toggleStatus() {
  if (!lastCreated.value || statusUpdating.value) {
    return;
  }
  const requestToken = authStore.token;
  const targetId = lastCreated.value.id;
  const nextStatus = lastCreated.value.status === "ACTIVE" ? "DISABLED" : "ACTIVE";
  statusUpdating.value = true;
  try {
    const updated = await updateAccountStatus(targetId, nextStatus);
    if (requestToken !== authStore.token) return;
    lastCreated.value = updated;
    uni.showToast({ title: `已切换为 ${nextStatus}`, icon: "success" });
  } catch (err) {
    if (requestToken === authStore.token) {
      uni.showToast({ title: (err as Error).message || "操作失败", icon: "none" });
    }
  } finally {
    statusUpdating.value = false;
  }
}
</script>

<style>
.page {
  min-height: 100vh;
  padding: 32rpx 24rpx;
  background-color: #f8fafc;
  box-sizing: border-box;
}

.card {
  max-width: 720rpx;
  margin: 0 auto;
  padding: 36rpx 28rpx;
  background-color: #ffffff;
  border-radius: 14rpx;
  border: 2rpx solid #e2e8f0;
}

.title {
  display: block;
  font-size: 36rpx;
  font-weight: 700;
  color: #0f172a;
}

.subtitle {
  display: block;
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #64748b;
}

.warn {
  margin-top: 32rpx;
  padding: 24rpx;
  font-size: 26rpx;
  color: #991b1b;
  background-color: #fef2f2;
  border-radius: 10rpx;
}

.form {
  margin-top: 28rpx;
}

.input,
.picker {
  height: 82rpx;
  line-height: 82rpx;
  margin-bottom: 18rpx;
  padding: 0 22rpx;
  font-size: 26rpx;
  background-color: #f8fafc;
  border: 2rpx solid #cbd5e1;
  border-radius: 10rpx;
}

.btn-primary {
  background-color: #2563eb;
  color: #ffffff;
  font-size: 28rpx;
}

.result-box {
  margin-top: 28rpx;
  padding: 22rpx;
  background-color: #f0fdf4;
  border: 2rpx solid #86efac;
  border-radius: 10rpx;
}

.result-title {
  display: block;
  font-size: 28rpx;
  font-weight: 600;
  color: #166534;
}

.result-meta {
  display: block;
  margin: 10rpx 0 18rpx 0;
  font-size: 24rpx;
  color: #334155;
}

.btn-danger {
  background-color: #dc2626;
  color: #ffffff;
}

.btn-secondary {
  background-color: #0f766e;
  color: #ffffff;
}

.status-section {
  margin-top: 36rpx;
  padding-top: 28rpx;
  border-top: 2rpx solid #e2e8f0;
}

.section-subtitle {
  display: block;
  margin-bottom: 16rpx;
  font-size: 28rpx;
  font-weight: 600;
  color: #1e293b;
}

.status-actions {
  display: flex;
  gap: 16rpx;
}

@media (min-width: 768px) {
  .card {
    max-width: 560px;
  }
}
</style>
