import { computed, ref } from "vue";
import { defineStore } from "pinia";
import { getMe, type AccountInfo, type LoginResult } from "@/api/auth";
import {
  clearStoredToken,
  getStoredToken,
  registerUnauthorizedHandler,
  setStoredToken,
} from "@/request";

const ACCOUNT_STORAGE_KEY = "foodview_account_info";

function readStoredAccount(): AccountInfo | null {
  try {
    const raw = uni.getStorageSync(ACCOUNT_STORAGE_KEY);
    if (!raw) {
      return null;
    }
    return typeof raw === "string" ? (JSON.parse(raw) as AccountInfo) : (raw as AccountInfo);
  } catch {
    return null;
  }
}

export const useAuthStore = defineStore("auth", () => {
  const token = ref<string>(getStoredToken());
  const account = ref<AccountInfo | null>(readStoredAccount());

  const isLoggedIn = computed(() => Boolean(token.value && account.value));
  const role = computed(() => account.value?.role ?? "VISITOR");

  function setSession(result: LoginResult) {
    token.value = result.token;
    account.value = result.account;
    setStoredToken(result.token);
    uni.setStorageSync(ACCOUNT_STORAGE_KEY, JSON.stringify(result.account));
  }

  function clearSession(showToast = false) {
    const wasLoggedIn = Boolean(token.value);
    token.value = "";
    account.value = null;
    clearStoredToken();
    try {
      uni.removeStorageSync(ACCOUNT_STORAGE_KEY);
    } catch {
      // ignore storage cleanup errors
    }
    if (showToast && wasLoggedIn) {
      uni.showToast({ title: "登录状态已失效，已切换为访客浏览", icon: "none" });
    }
  }

  async function refreshMe() {
    const requestToken = token.value;
    if (!requestToken) {
      return null;
    }
    const me = await getMe();
    // 若请求期间已退出或切换为其他账号，忽略旧响应，避免旧账号覆写当前会话
    if (token.value !== requestToken) {
      return null;
    }
    account.value = me;
    uni.setStorageSync(ACCOUNT_STORAGE_KEY, JSON.stringify(me));
    return me;
  }

  registerUnauthorizedHandler(() => {
    clearSession(true);
  });

  return {
    token,
    account,
    isLoggedIn,
    role,
    setSession,
    clearSession,
    refreshMe,
  };
});
