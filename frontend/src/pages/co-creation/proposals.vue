<template>
  <FvPage title="新品建议" subtitle="看看大家想吃什么，也可以投票支持。" show-back>
    <FvCard v-if="auth.role === 'STUDENT'" title="我想推荐">
      <FvField label="菜名" control-id="proposal-name" required hint="最多 64 字">
        <input id="proposal-name" class="entry" aria-labelledby="proposal-name-label" aria-required="true"
          aria-describedby="proposal-name-hint" v-model="name" :disabled="busy" maxlength="128" placeholder="例如番茄牛肉面" />
      </FvField>
      <FvField label="建议内容" control-id="proposal-detail" required hint="最多 500 字">
        <textarea id="proposal-detail" class="entry detail" aria-labelledby="proposal-detail-label" aria-required="true"
          aria-describedby="proposal-detail-hint" v-model="description" :disabled="busy" maxlength="1000" placeholder="说说口味或做法" />
      </FvField>
      <FvField label="期望档口编号（选填）" control-id="proposal-stall">
        <input id="proposal-stall" class="entry" aria-labelledby="proposal-stall-label" v-model="stall"
          :disabled="busy" type="number" placeholder="不限档口可留空" />
      </FvField>
      <button class="submit" :disabled="busy" @click="submit">提交审核</button>
    </FvCard>
    <navigator v-else-if="!auth.isLoggedIn" url="/pages/account/login">登录学生账号后可以提交建议和投票</navigator>
    <view class="bar">
      <text class="title">已通过的建议 · {{ total }}</text>
      <button size="mini" :disabled="busy" @click="toggleSort">{{ sort === 'LATEST' ? '按票数看' : '按最新看' }}</button>
    </view>
    <button v-if="failed" :disabled="busy" @click="load(page)">加载失败，点击重试</button>
    <text v-else-if="busy && !rows.length">加载中…</text>
    <FvEmpty v-else-if="!rows.length" title="暂无新品建议" description="建议审核通过后会显示在这里。" />
    <FvCard v-for="item in rows" :key="item.id" :title="item.proposedName">
      <view class="description">{{ item.description }}</view>
      <text v-if="item.expectedStallId">期望档口 #{{ item.expectedStallId }}</text>
      <view class="bar">
        <text>{{ item.voteCount }} 票</text>
        <button v-if="auth.role === 'STUDENT'" size="mini" :disabled="busy" @click="vote(item)">
          {{ item.voted ? '撤票' : '投票' }}
        </button>
      </view>
    </FvCard>
    <view v-if="total > 10" class="bar">
      <button size="mini" :disabled="busy || page === 1" @click="load(page - 1)">上一页</button>
      <text>第 {{ page }} 页</text>
      <button size="mini" :disabled="busy || page * 10 >= total" @click="load(page + 1)">下一页</button>
    </view>
  </FvPage>
</template>

<script setup lang="ts">
import FvPage from "@/components/FvPage.vue";
import FvCard from "@/components/FvCard.vue";
import FvField from "@/components/FvField.vue";
import FvEmpty from "@/components/FvEmpty.vue";
import { ref, watch } from "vue";
import { onShow } from "@dcloudio/uni-app";
import { useAuthStore } from "@/stores/auth";
import { listProposals, submitProposal, setProposalVote, type Proposal } from "@/api/proposals";

const auth = useAuthStore();
const name = ref("");
const description = ref("");
const stall = ref("");
const sort = ref<"LATEST" | "VOTES">("LATEST");
const page = ref(1);
const total = ref(0);
const rows = ref<Proposal[]>([]);
const busy = ref(false);
const failed = ref(false);

function clearForm() {
  name.value = description.value = stall.value = "";
}

watch(() => auth.token, () => {
  clearForm();
  rows.value = [];
  total.value = 0;
  page.value = 1;
  failed.value = true;
});

function toast(title: string) {
  uni.showToast({ title, icon: "none" });
}

async function load(target: number, action?: () => Promise<unknown>) {
  if (busy.value) return;
  const token = auth.token;
  busy.value = true;
  try {
    if (action) {
      try {
        await action();
      } catch (error) {
        if (token === auth.token) toast(error instanceof Error ? error.message : "操作失败，请重试");
        return;
      }
    }
    if (token !== auth.token) return;
    const result = await listProposals(target, sort.value);
    if (token !== auth.token) return;
    rows.value = result.records;
    total.value = result.total;
    page.value = target;
    failed.value = false;
  } catch (error) {
    if (token !== auth.token) return;
    failed.value = true;
    rows.value = [];
    toast(error instanceof Error ? error.message : "请求失败，请重试");
  } finally {
    busy.value = false;
  }
}

function toggleSort() {
  sort.value = sort.value === "LATEST" ? "VOTES" : "LATEST";
  load(1);
}

async function submit() {
  const title = name.value.trim();
  const detail = description.value.trim();
  const id = stall.value ? Number(stall.value) : undefined;
  if (!title || !detail) return toast("请填写菜名和描述");
  if ([...title].length > 64 || [...detail].length > 500) return toast("菜名或描述过长");
  if (id !== undefined && (!Number.isSafeInteger(id) || id <= 0)) return toast("档口编号无效");
  const token = auth.token;
  await load(page.value, async () => {
    await submitProposal(title, detail, id);
    if (token === auth.token) {
      clearForm();
      toast("已提交，审核通过后展示");
    }
  });
}

function vote(item: Proposal) {
  const token = auth.token;
  return load(page.value, async () => {
    try {
      await setProposalVote(item.id, !item.voted);
    } catch (error) {
      // 其他端可能已投票或撤票，只刷新，不自动重发写请求。
      if (token === auth.token) toast(error instanceof Error ? error.message : "请核对最新票数");
    }
  });
}

onShow(() => load(page.value));
</script>

<style scoped>
.submit { width: 100%; background: var(--fv-accent, #2563eb); color: var(--fv-surface, #fff); }
.title { font-size: var(--fv-font-lg, 34rpx); font-weight: 600; }
.description { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
.bar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--fv-space-xs, 12rpx); margin: var(--fv-space-sm, 20rpx) 0; }
.bar button { margin: 0; color: var(--fv-accent, #2563eb); }
.entry { box-sizing: border-box; width: 100%; height: 84rpx; border: 2rpx solid var(--fv-border, #cbd5e1); border-radius: var(--fv-radius, 12rpx); padding: var(--fv-space-xs, 12rpx); }
.detail { height: 180rpx; }
navigator { color: var(--fv-accent, #2563eb); }
button[disabled] { opacity: 0.6; }
</style>
