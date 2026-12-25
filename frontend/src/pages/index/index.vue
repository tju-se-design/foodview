<template>
  <view class="content">
    <image class="logo" src="/static/logo.png" />
    <view class="text-area">
      <text class="title">{{ title }}</text>
    </view>
    <text class="status-line">
      当前身份：{{ authStore.isLoggedIn ? `${authStore.account?.nickname} (${authStore.role})` : "访客（公开只读）" }}
    </text>
    <view class="actions">
      <button class="check" :loading="loading" @click="checkBackend">检查后端连通性</button>
      <button v-if="!authStore.isLoggedIn" class="nav-btn" @click="goPage('/pages/account/login')">
        去登录
      </button>
      <button v-else class="nav-btn" @click="logout">退出登录</button>
      <button class="nav-btn" @click="goPage('/pages/account/notifications')">站内通知</button>
      <button
        v-if="authStore.role === 'OPERATOR'"
        class="nav-btn"
        @click="goPage('/pages/account/admin-accounts')"
      >
        内部账号管理
      </button>
    </view>
    <text class="result">{{ result }}</text>
  </view>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { ping } from "@/api/ping";
import { useAuthStore } from "@/stores/auth";

const authStore = useAuthStore();
const title = ref("食见 FoodView");
const loading = ref(false);
const result = ref("尚未检查");

async function checkBackend() {
  loading.value = true;
  result.value = "请求中";
  try {
    const data = await ping();
    result.value = `后端返回：${data.status}`;
  } catch (error) {
    result.value = `失败：${(error as Error).message}`;
  } finally {
    loading.value = false;
  }
}

function goPage(url: string) {
  uni.navigateTo({ url });
}

function logout() {
  authStore.clearSession(false);
  uni.showToast({ title: "已退出为访客态", icon: "none" });
}
</script>

<style>
.content {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40rpx 28rpx;
}

.logo {
  height: 180rpx;
  width: 180rpx;
  margin-top: 80rpx;
  margin-bottom: 36rpx;
}

.text-area {
  display: flex;
  justify-content: center;
}

.title {
  font-size: 36rpx;
  font-weight: 700;
  color: #0f172a;
}

.status-line {
  margin-top: 18rpx;
  font-size: 26rpx;
  color: #475569;
}

.actions {
  display: flex;
  flex-direction: column;
  gap: 20rpx;
  width: 420rpx;
  margin-top: 44rpx;
}

.check,
.nav-btn {
  width: 100%;
  font-size: 28rpx;
}

.result {
  margin-top: 30rpx;
  font-size: 26rpx;
  color: #64748b;
}
</style>
