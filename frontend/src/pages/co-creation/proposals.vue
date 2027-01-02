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
      <FvField label="期望档口（选填）">
        <!-- #ifdef H5 -->
        <select aria-label="选择食堂" class="entry choice" :value="canteenIndex"
          :disabled="busy || !canteens.length" @change="selectCanteen(Number(($event.target as HTMLSelectElement).value))">
          <option v-for="(label, index) in canteenNames" :key="index" :value="index">{{ label }}</option>
        </select>
        <select v-if="canteenIndex" aria-label="选择档口" class="entry choice" v-model.number="stallIndex"
          :disabled="busy || loadingStalls || !stalls.length">
          <option v-for="(label, index) in stallNames" :key="index" :value="index">{{ label }}</option>
        </select>
        <!-- #endif -->
        <!-- #ifndef H5 -->
        <picker :range="canteenNames" :value="canteenIndex" :disabled="busy || !canteens.length"
          @change="selectCanteen(Number($event.detail.value))">
          <view class="entry choice">{{ canteenNames[canteenIndex] }} ▾</view>
        </picker>
        <picker v-if="canteenIndex" :range="stallNames" :value="stallIndex"
          :disabled="busy || loadingStalls || !stalls.length" @change="stallIndex = Number($event.detail.value)">
          <view class="entry choice">{{ loadingStalls ? '正在加载档口…' : stallNames[stallIndex] }} ▾</view>
        </picker>
        <!-- #endif -->
        <button v-if="catalogFailed" size="mini" :disabled="busy" @click="loadCanteens">食堂加载失败，重试</button>
        <button v-else-if="stallFailed" size="mini" :disabled="busy" @click="selectCanteen(canteenIndex)">档口加载失败，重试</button>
        <text v-else-if="canteenIndex && !loadingStalls && !stalls.length">该食堂暂无可选档口</text>
      </FvField>
      <view v-if="matches.length" class="notice">
        <text>已有同名菜品，可以直接投想尝票。做法不同也可以继续提交建议。</text>
        <view v-for="dish in matches" :key="dish.id" class="match">
          <text>{{ dish.dishName }} · {{ dish.category }}</text>
          <FvWantVote :archive-id="dish.id" />
        </view>
      </view>
      <text v-else-if="checkFailed">暂时无法查询同名菜品，可以重试或继续提交。</text>
      <button v-if="checkFailed" :disabled="busy" @click="submit()">重新查询</button>
      <button v-if="matches.length || checkFailed" class="submit" :disabled="busy || loadingStalls"
        @click="submit(true)">继续提交建议</button>
      <button v-else class="submit" :disabled="busy || loadingStalls" @click="submit()">提交审核</button>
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
      <text v-if="item.expectedStallName">期望档口：{{ item.expectedCanteenName }} · {{ item.expectedStallName }}</text>
      <text v-else-if="item.expectedStallId">原期望档口已不可用</text>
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
import FvWantVote from "@/components/FvWantVote.vue";
import type { DishArchive } from "@/api/dish";
import { listCanteens, getCanteen, type Canteen, type Stall } from "@/api/shop";
import { computed, ref, watch } from "vue";
import { onShow } from "@dcloudio/uni-app";
import { useAuthStore } from "@/stores/auth";
import { matchProposals, listProposals, submitProposal, setProposalVote, type Proposal } from "@/api/proposals";

const auth = useAuthStore();
const name = ref("");
const description = ref("");
const canteens = ref<Canteen[]>([]);
const stalls = ref<Stall[]>([]);
const canteenIndex = ref(0);
const stallIndex = ref(0);
const canteenNames = computed(() => ["选择食堂（默认不限档口）", ...canteens.value.map(c => c.name)]);
const stallNames = computed(() => ["不限档口", ...stalls.value.map(s => s.name)]);
const loadingStalls = ref(false);
const catalogFailed = ref(false);
const stallFailed = ref(false);
const matches = ref<DishArchive[]>([]);
const checkFailed = ref(false);
let selection = 0;
const sort = ref<"LATEST" | "VOTES">("LATEST");
const page = ref(1);
const total = ref(0);
const rows = ref<Proposal[]>([]);
const busy = ref(false);
const failed = ref(false);

async function loadCanteens() {
  if (auth.role !== "STUDENT" || canteens.value.length) return;
  catalogFailed.value = false;
  try {
    canteens.value = await listCanteens();
  } catch {
    catalogFailed.value = true;
  }
}

async function selectCanteen(index: number) {
  const version = ++selection;
  canteenIndex.value = index;
  stallIndex.value = 0;
  stalls.value = [];
  stallFailed.value = false;
  const canteen = canteens.value[index - 1];
  loadingStalls.value = Boolean(canteen);
  if (!canteen) return;
  try {
    const result = await getCanteen(canteen.id);
    if (version === selection) {
      stalls.value = result.stalls.filter(s => s.status === "ACTIVE" && s.canteenId === canteen.id);
    }
  } catch {
    if (version === selection) stallFailed.value = true;
  } finally {
    if (version === selection) loadingStalls.value = false;
  }
}

watch(name, () => {
  matches.value = [];
  checkFailed.value = false;
}, { flush: "sync" });

function clearForm() {
  name.value = description.value = "";
  void selectCanteen(0);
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

async function submit(confirmed = false) {
  if (busy.value || loadingStalls.value || auth.role !== "STUDENT") return;
  const title = name.value.trim();
  const detail = description.value.trim();
  const id = stalls.value[stallIndex.value - 1]?.id;
  if (!title || !detail) return toast("请填写菜名和描述");
  if ([...title].length > 64 || [...detail].length > 500) return toast("菜名或描述过长");
  if (stallIndex.value && !id) return toast("请重新选择档口");
  const token = auth.token;
  if (!confirmed || (!matches.value.length && !checkFailed.value)) {
    busy.value = true;
    checkFailed.value = false;
    try {
      const found = await matchProposals(title);
      if (token !== auth.token || name.value.trim() !== title) return;
      matches.value = found;
      if (found.length) return;
    } catch {
      if (token === auth.token && name.value.trim() === title) checkFailed.value = true;
      return;
    } finally {
      busy.value = false;
    }
  }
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

onShow(() => {
  void loadCanteens();
  return load(page.value);
});
</script>

<style scoped>
.submit { width: 100%; background: var(--fv-accent, #2563eb); color: var(--fv-surface, #fff); }
.title { font-size: var(--fv-font-lg, 34rpx); font-weight: 600; }
.description { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
.bar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--fv-space-xs, 12rpx); margin: var(--fv-space-sm, 20rpx) 0; }
.bar button { margin: 0; color: var(--fv-accent, #2563eb); }
.entry { box-sizing: border-box; width: 100%; height: 84rpx; border: 2rpx solid var(--fv-border, #cbd5e1); border-radius: var(--fv-radius, 12rpx); padding: var(--fv-space-xs, 12rpx); }
.choice { display: flex; align-items: center; margin-bottom: 12rpx; }
.notice { padding: 20rpx; margin-bottom: 20rpx; background: #f1f6ff; border-radius: 16rpx; }
.match { margin-top: 16rpx; padding-top: 16rpx; border-top: 1px solid #cbd5e1; }
.detail { height: 180rpx; }
navigator { color: var(--fv-accent, #2563eb); }
button[disabled] { opacity: 0.6; }
</style>
