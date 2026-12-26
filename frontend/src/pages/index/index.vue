<template>
  <view class="content">
    <image class="logo" src="/static/logo.png" />
    <view class="text-area">
      <text class="title">{{ title }}</text>
    </view>
    <text class="status-line">
      当前身份：{{ authStore.isLoggedIn ? `${authStore.account?.nickname} (${authStore.role})` : "访客（公开只读）" }}
    </text>
    <text v-if="authStore.account?.mustChangePassword" class="pwd-notice">
      当前内部账号首次登录须先修改初始密码，改密完成后方可访问其他受保护功能
    </text>
    <view class="actions">
      <button class="nav-btn" @click="goPage('/pages/dish/search')">按菜名搜索</button>
      <button class="nav-btn" @click="goPage('/pages/visitor/canteens')">浏览食堂</button>
      <button
        v-if="authStore.isLoggedIn && (authStore.role === 'STALL_STAFF' || authStore.role === 'CANTEEN_ADMIN')"
        class="nav-btn"
        @click="goPage('/pages/stall/manage')"
      >
        档口管理
      </button>
      <button class="check" :loading="loading" @click="checkBackend">检查后端连通性</button>
      <button v-if="!authStore.isLoggedIn" class="nav-btn" @click="goPage('/pages/account/login')">
        去登录
      </button>
      <button v-else class="nav-btn" @click="logout">退出登录</button>
      <button
        v-if="authStore.account?.accountType === 'INTERNAL'"
        class="nav-btn"
        @click="showPwdPanel = !showPwdPanel"
      >
        {{ showPwdPanel ? "收起修改密码" : "修改内部密码" }}
      </button>
      <button class="nav-btn" @click="goPage('/pages/account/notifications')">站内通知</button>
      <button
        v-if="authStore.role === 'OPERATOR'"
        class="nav-btn"
        @click="goPage('/pages/account/admin-accounts')"
      >
        内部账号管理
      </button>
    </view>
    <view v-if="showPwdPanel && authStore.account?.accountType === 'INTERNAL'" class="pwd-box">
      <input v-model="oldPassword" class="pwd-input" password placeholder="请输入原密码" />
      <input v-model="newPassword" class="pwd-input" password placeholder="请输入新密码（8~64位）" />
      <button class="nav-btn" :loading="changingPwd" @click="handleChangePassword">确认修改密码</button>
    </view>
    <text class="result">{{ result }}</text>
  </view>
</template>

<script setup lang="ts">
import { ref, watchEffect } from "vue";
import { changePassword } from "@/api/auth";
import { ping } from "@/api/ping";
import { useAuthStore } from "@/stores/auth";

const authStore = useAuthStore();
const title = ref("食见 FoodView");
const loading = ref(false);
const result = ref("尚未检查");
const showPwdPanel = ref(false);
const oldPassword = ref("");
const newPassword = ref("");
const changingPwd = ref(false);

watchEffect(() => {
  if (authStore.account?.mustChangePassword) {
    showPwdPanel.value = true;
  }
});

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
  showPwdPanel.value = false;
  oldPassword.value = "";
  newPassword.value = "";
  authStore.clearSession(false);
  uni.showToast({ title: "已退出为访客态", icon: "none" });
}

async function handleChangePassword() {
  if (!oldPassword.value || newPassword.value.length < 8) {
    uni.showToast({ title: "请输入原密码及至少 8 位新密码", icon: "none" });
    return;
  }
  changingPwd.value = true;
  try {
    await changePassword(oldPassword.value, newPassword.value);
    oldPassword.value = "";
    newPassword.value = "";
    showPwdPanel.value = false;
    await authStore.refreshMe();
    uni.showToast({ title: "密码已更新", icon: "success" });
  } catch (err) {
    uni.showToast({ title: (err as Error).message || "改密失败", icon: "none" });
  } finally {
    changingPwd.value = false;
  }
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

.pwd-notice {
  margin-top: 12rpx;
  font-size: 24rpx;
  color: #b45309;
}

.pwd-box {
  width: 420rpx;
  margin-top: 24rpx;
  padding: 20rpx;
  background-color: #f8fafc;
  border: 2rpx solid #cbd5e1;
  border-radius: 10rpx;
  box-sizing: border-box;
}

.pwd-input {
  height: 76rpx;
  margin-bottom: 16rpx;
  padding: 0 20rpx;
  font-size: 26rpx;
  background-color: #ffffff;
  border: 2rpx solid #cbd5e1;
  border-radius: 8rpx;
}
</style>
