<template>
  <view class="page">
    <view class="header">
      <text class="title">站内通知</text>
      <text class="badge">未读 {{ unreadCount }}</text>
    </view>

    <view v-if="!authStore.isLoggedIn" class="empty">
      <text class="empty-text">请先登录后查看站内通知</text>
      <button class="btn-primary" @click="goLogin">去登录</button>
    </view>

    <view v-else-if="loading && records.length === 0" class="empty">
      <text class="empty-text">加载中...</text>
    </view>

    <view v-else-if="records.length === 0" class="empty">
      <text class="empty-text">暂无站内通知</text>
    </view>

    <view v-else class="list">
      <view
        v-for="item in records"
        :key="item.id"
        class="item"
        :class="{ unread: !item.isRead }"
        @click="handleRead(item)"
      >
        <view class="item-top">
          <text class="item-title">{{ item.title }}</text>
          <text class="item-state">{{ item.isRead ? "已读" : "未读" }}</text>
        </view>
        <text class="item-content">{{ item.content }}</text>
        <text class="item-time">{{ item.createdAt }}</text>
      </view>

      <view v-if="hasMore" class="load-more">
        <button class="btn-more" :loading="loading" @click="loadMore">
          加载更多（{{ records.length }} / {{ total }}）
        </button>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { onShow } from "@dcloudio/uni-app";
import {
  getNotifications,
  markNotificationRead,
  type NotificationItem,
} from "@/api/notification";
import { useAuthStore } from "@/stores/auth";

const PAGE_SIZE = 20;

const authStore = useAuthStore();
const loading = ref(false);
const unreadCount = ref(0);
const total = ref(0);
const currentPage = ref(1);
const records = ref<NotificationItem[]>([]);
const readingIds = new Set<number>();
const confirmedReadIds = new Set<number>();
let activeToken = authStore.token;
let activeLoadSeq = 0;

const hasMore = computed(() => records.value.length < total.value);

function resetState(nextToken = "") {
  activeLoadSeq += 1;
  loading.value = false;
  records.value = [];
  unreadCount.value = 0;
  total.value = 0;
  currentPage.value = 1;
  readingIds.clear();
  confirmedReadIds.clear();
  activeToken = nextToken;
}

// 统一同步当前页面归属账号：区分“正在加载/已绑定账号”，避免同一事件循环内 onShow 与 watch 重复重置
function syncSession(nextToken: string) {
  if (nextToken !== activeToken) {
    resetState(nextToken);
  }
}

// 身份退出或切换账号时立即清空上一账号的列表、未读数、分页与标读状态，杜绝跨账号残留
watch(
  () => authStore.token,
  (nextToken) => {
    syncSession(nextToken);
  },
);

async function loadPage(page: number, append: boolean) {
  const requestToken = authStore.token;
  if (!authStore.isLoggedIn || !requestToken) {
    resetState("");
    return;
  }
  syncSession(requestToken);
  const loadSeq = ++activeLoadSeq;
  loading.value = true;
  try {
    const res = await getNotifications({ page, size: PAGE_SIZE });
    if (authStore.token !== requestToken || activeToken !== requestToken || loadSeq !== activeLoadSeq) {
      return;
    }
    let staleUnreadAdjust = 0;
    const normalized = res.records.map((record) => {
      if (!record.isRead && confirmedReadIds.has(record.id)) {
        staleUnreadAdjust += 1;
        return { ...record, isRead: true };
      }
      return record;
    });
    if (append) {
      const existingIds = new Set(records.value.map((record) => record.id));
      records.value = [...records.value, ...normalized.filter((record) => !existingIds.has(record.id))];
    } else {
      records.value = normalized;
    }
    total.value = res.total;
    currentPage.value = res.page;
    unreadCount.value = Math.max(0, res.unreadCount - staleUnreadAdjust);
  } catch (err) {
    if (authStore.token === requestToken && activeToken === requestToken && loadSeq === activeLoadSeq) {
      uni.showToast({ title: (err as Error).message || "加载通知失败", icon: "none" });
    }
  } finally {
    if (loadSeq === activeLoadSeq) {
      loading.value = false;
    }
  }
}

async function loadMore() {
  if (loading.value || !hasMore.value) {
    return;
  }
  await loadPage(currentPage.value + 1, true);
}

async function handleRead(item: NotificationItem) {
  if (item.isRead || readingIds.has(item.id) || confirmedReadIds.has(item.id)) {
    return;
  }
  const requestToken = authStore.token;
  if (!requestToken) {
    return;
  }
  syncSession(requestToken);
  readingIds.add(item.id);
  try {
    await markNotificationRead(item.id);
    if (authStore.token !== requestToken || activeToken !== requestToken) {
      return;
    }
    const alreadyConfirmed = confirmedReadIds.has(item.id);
    confirmedReadIds.add(item.id);
    // 始终按 ID 查找当前列表中的最新对象，避免列表先返回替换对象引用后漏改
    const target = records.value.find((record) => record.id === item.id);
    if (target && !target.isRead) {
      target.isRead = true;
      if (!alreadyConfirmed) {
        unreadCount.value = Math.max(0, unreadCount.value - 1);
      }
    } else if (!target && !item.isRead && !alreadyConfirmed) {
      unreadCount.value = Math.max(0, unreadCount.value - 1);
    }
    // 若标读完成时存在更早发出的在途列表查询，立即令旧查询失效并按最新服务端状态重拉
    if (loading.value) {
      activeLoadSeq += 1;
      loading.value = false;
      void loadPage(1, false);
    }
  } catch (err) {
    if (authStore.token === requestToken && activeToken === requestToken) {
      uni.showToast({ title: (err as Error).message || "操作失败", icon: "none" });
    }
  } finally {
    if (activeToken === requestToken) {
      readingIds.delete(item.id);
    }
  }
}

function goLogin() {
  uni.navigateTo({ url: "/pages/account/login" });
}

onShow(() => {
  loadPage(1, false);
});
</script>

<style>
.page {
  min-height: 100vh;
  padding: 28rpx;
  background-color: #f8fafc;
  box-sizing: border-box;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 24rpx;
}

.title {
  font-size: 36rpx;
  font-weight: 700;
  color: #0f172a;
}

.badge {
  padding: 6rpx 18rpx;
  font-size: 24rpx;
  color: #1d4ed8;
  background-color: #dbeafe;
  border-radius: 999rpx;
}

.empty {
  padding: 100rpx 32rpx;
  text-align: center;
  background-color: #ffffff;
  border-radius: 14rpx;
  border: 2rpx solid #e2e8f0;
}

.empty-text {
  display: block;
  margin-bottom: 24rpx;
  font-size: 28rpx;
  color: #64748b;
}

.btn-primary {
  width: 240rpx;
  background-color: #2563eb;
  color: #ffffff;
  font-size: 26rpx;
}

.list {
  display: flex;
  flex-direction: column;
  gap: 18rpx;
}

.item {
  padding: 24rpx;
  background-color: #ffffff;
  border-radius: 12rpx;
  border: 2rpx solid #e2e8f0;
}

.item.unread {
  border-left: 8rpx solid #2563eb;
  background-color: #f8faff;
}

.item-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.item-title {
  font-size: 28rpx;
  font-weight: 600;
  color: #0f172a;
}

.item-state {
  font-size: 22rpx;
  color: #2563eb;
}

.item-content {
  display: block;
  margin-top: 12rpx;
  font-size: 26rpx;
  color: #334155;
  line-height: 1.5;
}

.item-time {
  display: block;
  margin-top: 12rpx;
  font-size: 22rpx;
  color: #94a3b8;
}

.load-more {
  margin-top: 12rpx;
}

.btn-more {
  font-size: 26rpx;
  color: #334155;
  background-color: #ffffff;
  border: 2rpx solid #cbd5e1;
}

@media (min-width: 768px) {
  .page {
    max-width: 760px;
    margin: 0 auto;
  }
}
</style>
