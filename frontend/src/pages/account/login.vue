<template>
  <view class="page">
    <view class="card">
      <text class="title">登录食见 FoodView</text>
      <text class="subtitle">访客可直接浏览食堂与菜品；登录解锁评价、投票与反馈跟踪</text>

      <!-- #ifdef MP-WEIXIN -->
      <view class="section">
        <button class="btn-primary" :loading="wechatLoading" @click="handleWechatLogin">
          微信一键授权登录（学生）
        </button>
      </view>
      <!-- #endif -->

      <view class="section">
        <text class="section-title">内部账号登录（档口 / 食堂 / 校方 / 运营）</text>
        <input
          v-model="username"
          class="input"
          type="text"
          placeholder="请输入内部用户名"
        />
        <input
          v-model="password"
          class="input"
          password
          placeholder="请输入密码"
        />
        <button class="btn-secondary" :loading="internalLoading" @click="handleInternalLogin">
          内部账号登录
        </button>
      </view>

      <!-- #ifdef H5 -->
      <view v-if="isDevMode" class="section dev-box">
        <text class="section-title">本地开发快捷测试登录（仅开发构建可见）</text>
        <view class="dev-grid">
          <button
            v-for="item in devAccounts"
            :key="item.key"
            class="btn-dev"
            size="mini"
            :disabled="devLoading"
            @click="handleDevLogin(item.key)"
          >
            {{ item.label }}
          </button>
        </view>
      </view>
      <!-- #endif -->

      <text v-if="errorText" class="error-text">{{ errorText }}</text>

      <view class="footer-actions">
        <button class="btn-ghost" @click="continueAsVisitor">暂不登录，以访客身份浏览</button>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, watch } from "vue";
import { onHide, onUnload } from "@dcloudio/uni-app";
import { internalLogin, wechatLogin } from "@/api/auth";
import { useAuthStore } from "@/stores/auth";

const authStore = useAuthStore();
const username = ref("");
const password = ref("");
const errorText = ref("");
const wechatLoading = ref(false);
const internalLoading = ref(false);
const devLoading = ref(false);

// #ifdef H5
const isDevMode = import.meta.env.DEV;
const devAccounts = import.meta.env.DEV
  ? [
      { key: "student_demo", label: "演示学生" },
      { key: "stall_demo", label: "档口员工" },
      { key: "canteen_admin_demo", label: "食堂管理员" },
      { key: "school_admin_demo", label: "校方管理员" },
      { key: "operator_demo", label: "平台运营" },
    ]
  : [];
// #endif

// 同一页只接受最后一次登录意图。离开页面也要撤销尚未返回的请求。
let attempt = 0;
let returnTimer: ReturnType<typeof setTimeout> | undefined;

function stopReturnTimer() {
  if (returnTimer !== undefined) {
    clearTimeout(returnTimer);
    returnTimer = undefined;
  }
}

function cancelLogin() {
  stopReturnTimer();
  attempt += 1;
  wechatLoading.value = false;
  internalLoading.value = false;
  devLoading.value = false;
}
watch(() => authStore.token, cancelLogin, { flush: "sync" });
onHide(stopReturnTimer);
onUnload(cancelLogin);

function finishLogin() {
  cancelLogin();
  uni.showToast({ title: "登录成功", icon: "success" });
  password.value = "";
  const pages = getCurrentPages();
  const canGoBack = pages.length > 1;
  const loginPage = pages[pages.length - 1];
  const current = attempt;
  const token = authStore.token;

  function stillOnLogin() {
    const stack = getCurrentPages();
    return current === attempt && authStore.token === token && stack[stack.length - 1] === loginPage;
  }

  function openHome() {
    uni.reLaunch({
      url: "/pages/index/index",
      fail: () => {
        if (stillOnLogin()) {
          errorText.value = !canGoBack
            ? "登录成功，首页打开失败，请重新进入应用"
            : "登录成功，自动返回失败，请手动返回";
        }
      },
    });
  }

  if (!canGoBack) {
    openHome();
    return;
  }

  function recoverIfStuck() {
    if (current !== attempt || returnTimer === undefined) return;
    stopReturnTimer();
    if (stillOnLogin()) openHome();
  }

  // 微信可能报告 navigateBack:ok 却没有出栈。只在原登录页仍处于栈顶时补救一次。
  returnTimer = setTimeout(recoverIfStuck, 1500);
  uni.navigateBack({ delta: 1, fail: recoverIfStuck });
}

// #ifdef MP-WEIXIN
function handleWechatLogin() {
  cancelLogin();
  const current = attempt;
  errorText.value = "";
  wechatLoading.value = true;
  uni.login({
    provider: "weixin",
    success: async (res) => {
      if (current !== attempt) return;
      if (!res.code) {
        authStore.clearSession(false);
        errorText.value = "未获取到微信授权，已保持访客只读身份";
        wechatLoading.value = false;
        return;
      }
      try {
        const result = await wechatLogin(res.code);
        if (current !== attempt) return;
        authStore.setSession(result);
        finishLogin();
      } catch (err) {
        if (current !== attempt) return;
        authStore.clearSession(false);
        errorText.value = `${(err as Error).message || "登录暂不可用"}，已保持访客身份`;
      } finally {
        if (current === attempt) wechatLoading.value = false;
      }
    },
    fail: () => {
      if (current !== attempt) return;
      authStore.clearSession(false);
      errorText.value = "已取消微信授权，可继续以访客身份浏览";
      wechatLoading.value = false;
    },
  });
}
// #endif

async function handleInternalLogin() {
  cancelLogin();
  const current = attempt;
  errorText.value = "";
  if (!username.value.trim() || !password.value) {
    errorText.value = "请填写用户名和密码";
    return;
  }
  internalLoading.value = true;
  try {
    const result = await internalLogin(username.value.trim(), password.value);
    if (current !== attempt) return;
    authStore.setSession(result);
    finishLogin();
  } catch (err) {
    if (current !== attempt) return;
    errorText.value = (err as Error).message || "账号或密码错误";
  } finally {
    if (current === attempt) internalLoading.value = false;
  }
}

// #ifdef H5
async function handleDevLogin(mockKey: string) {
  cancelLogin();
  const current = attempt;
  if (!import.meta.env.DEV) {
    return;
  }
  errorText.value = "";
  devLoading.value = true;
  try {
    const { devLogin } = await import("@/api/auth");
    if (current !== attempt) return;
    const result = await devLogin(mockKey);
    if (current !== attempt) return;
    authStore.setSession(result);
    finishLogin();
  } catch (err) {
    if (current !== attempt) return;
    errorText.value = (err as Error).message || "开发测试登录失败";
  } finally {
    if (current === attempt) devLoading.value = false;
  }
}
// #endif

function continueAsVisitor() {
  cancelLogin();
  authStore.clearSession(false);
  uni.reLaunch({ url: "/pages/index/index" });
}
</script>

<style>
.page {
  min-height: 100vh;
  padding: 40rpx 28rpx;
  background-color: #f8fafc;
  box-sizing: border-box;
}

.card {
  max-width: 720rpx;
  margin: 0 auto;
  padding: 40rpx 32rpx;
  background-color: #ffffff;
  border-radius: 16rpx;
  border: 2rpx solid #e2e8f0;
}

.title {
  display: block;
  font-size: 38rpx;
  font-weight: 700;
  color: #0f172a;
}

.subtitle {
  display: block;
  margin-top: 12rpx;
  font-size: 24rpx;
  color: #64748b;
  line-height: 1.5;
}

.section {
  margin-top: 36rpx;
}

.section-title {
  display: block;
  margin-bottom: 16rpx;
  font-size: 26rpx;
  font-weight: 600;
  color: #334155;
}

.input {
  height: 84rpx;
  margin-bottom: 20rpx;
  padding: 0 24rpx;
  font-size: 28rpx;
  background-color: #f8fafc;
  border: 2rpx solid #cbd5e1;
  border-radius: 10rpx;
}

.btn-primary {
  background-color: #059669;
  color: #ffffff;
  font-size: 28rpx;
  border-radius: 10rpx;
}

.btn-secondary {
  background-color: #2563eb;
  color: #ffffff;
  font-size: 28rpx;
  border-radius: 10rpx;
}

.btn-ghost {
  background-color: transparent;
  color: #475569;
  font-size: 26rpx;
  border: 2rpx solid #cbd5e1;
  border-radius: 10rpx;
}

.dev-box {
  padding: 20rpx;
  background-color: #fffbeb;
  border: 2rpx dashed #f59e0b;
  border-radius: 12rpx;
}

.dev-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 14rpx;
}

.btn-dev {
  margin: 0;
  background-color: #ffffff;
  color: #92400e;
  border: 2rpx solid #fcd34d;
}

.error-text {
  display: block;
  margin-top: 24rpx;
  font-size: 24rpx;
  color: #dc2626;
}

.footer-actions {
  margin-top: 36rpx;
}

@media (min-width: 768px) {
  .card {
    max-width: 480px;
    padding: 32px;
  }
}
</style>
