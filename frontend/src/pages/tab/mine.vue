<template>
  <FvPage title="我的" subtitle="身份与功能入口" :show-back="false">
    <FvCard :title="authStore.isLoggedIn ? authStore.account?.nickname || '已登录' : '访客（公开只读）'"
      :subtitle="authStore.isLoggedIn ? `角色：${authStore.role}` : '登录后提交评价、反馈与投票'">
      <text v-if="authStore.account?.mustChangePassword" class="fv-mine-notice">
        当前内部账号首次登录须先修改初始密码
      </text>
      <template #footer>
        <button v-if="!authStore.isLoggedIn" class="fv-mine-action" @click="go('/pages/account/login')">
          去登录
        </button>
        <button v-else class="fv-mine-action" @click="logout">退出登录</button>
      </template>
    </FvCard>

    <template v-if="authStore.isLoggedIn">
      <FvCard title="我的记录">
        <template #footer>
          <button v-if="showMyFeedback" class="fv-mine-action" @click="go('/pages/feedback/mine')">我的反馈</button>
          <button class="fv-mine-action" @click="go('/pages/account/notifications')">站内通知</button>
        </template>
      </FvCard>

      <FvCard
        v-if="authStore.role === 'STALL_STAFF' || authStore.role === 'CANTEEN_ADMIN'"
        title="档口与食堂管理"
      >
        <template #footer>
          <button class="fv-mine-action" @click="go('/pages/stall/manage')">档口管理</button>
        </template>
      </FvCard>

      <FvCard v-if="authStore.role === 'OPERATOR'" title="平台运营">
        <template #footer>
          <button class="fv-mine-action" @click="go('/pages/account/admin-accounts')">
            内部账号管理
          </button>
        </template>
      </FvCard>
    </template>
    <FvEmpty v-else title="访客态" description="可浏览食堂、搜索菜品，登录后可评价与共创" />
  </FvPage>
</template>

<script setup lang="ts">
import { onShow } from "@dcloudio/uni-app";
import { computed } from "vue";
import FvPage from "@/components/FvPage.vue";
import FvCard from "@/components/FvCard.vue";
import FvEmpty from "@/components/FvEmpty.vue";
import { useAuthStore } from "@/stores/auth";

const authStore = useAuthStore();
// pages/feedback/mine.vue rejects any role other than STUDENT.
const showMyFeedback = computed(() => authStore.isLoggedIn && authStore.role === "STUDENT");

onShow(() => {
  void authStore.refreshMe().catch(() => undefined);
});

function go(url: string) {
  uni.navigateTo({ url });
}

function logout() {
  authStore.clearSession(false);
  uni.showToast({ title: "已退出为访客态", icon: "none" });
}
</script>

<style>
.fv-mine-notice {
  display: block;
  font-size: var(--fv-font-xs, 22rpx);
  color: var(--fv-danger, #b91c1c);
}

.fv-mine-action {
  margin-top: var(--fv-space-xs, 12rpx);
  font-size: var(--fv-font-sm, 26rpx);
}
</style>
