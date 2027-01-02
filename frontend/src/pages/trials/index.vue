<template>
  <FvPage :title="admin ? '管理试供' : '试供反馈'" :subtitle="name" show-back>
    <view class="trial">
      <text v-if="error" role="alert" class="error">{{ error }}</text>
      <text v-if="done">{{ done }}</text>
      <text v-else-if="!ready && busy">加载中…</text>
      <template v-else-if="ready && trial">
        <text>{{ trial.startAt }} 至 {{ trial.endAt }}（北京时间）</text>
        <text v-if="trial.description">{{ trial.description }}</text>
        <text v-if="!trial.acceptingFeedback">当前不在试供时间内</text>
        <button v-else-if="admin" :disabled="busy" @click="confirmEnd">提前结束并下架</button>
        <template v-else>
          <text>本次反馈仅用于试供，每人可提交一次。</text>
          <view v-for="(label, i) in labels" :key="label" class="rating">
            <text>{{ label }}</text>
            <button v-for="n in 5" :key="n" :class="{ chosen: scores[i] === n }"
              :aria-label="label + n + '分'" :disabled="busy" @click="scores[i] = n">{{ n }}</button>
          </view>
          <text>是否希望转为常规供应？</text>
          <view class="rating">
            <button :class="{ chosen: promote === true }" :disabled="busy" @click="promote = true">希望</button>
            <button :class="{ chosen: promote === false }" :disabled="busy" @click="promote = false">不希望</button>
          </view>
          <textarea v-model="note" :maxlength="500" placeholder="补充意见（选填）" />
          <button class="primary" :disabled="busy" @click="submit">提交试供反馈</button>
        </template>
      </template>
      <template v-else-if="ready && admin">
        <text>试供时长为 24 至 336 小时，按北京时间计算。活动结束时本档口菜品将自动下架。</text>
        <view v-for="slot in dates" :key="slot.title" class="rating">
          <text>{{ slot.title }}</text>
          <picker mode="date" :value="slot.day" @change="slot.day = $event.detail.value">
            <view>{{ slot.day || '选择日期' }}</view>
          </picker>
          <picker mode="time" :value="slot.time" @change="slot.time = $event.detail.value">
            <view>{{ slot.time || '选择时间' }}</view>
          </picker>
        </view>
        <textarea v-model="note" :maxlength="500" placeholder="试供说明（选填）" />
        <button class="primary" :disabled="busy" @click="start">发起试供</button>
      </template>
      <text v-else-if="ready">本次试供已结束或不存在</text>
      <button v-if="!done && !busy" @click="load">刷新试供状态</button>
    </view>
  </FvPage>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref } from "vue";
import { onLoad, onShow } from "@dcloudio/uni-app";
import FvPage from "@/components/FvPage.vue";
import { useAuthStore } from "@/stores/auth";
import { createTrial, currentTrial, endTrial, submitTrial, type Trial } from "@/api/trials";

const auth = useAuthStore();
const admin = computed(() => auth.role === "CANTEEN_ADMIN");
const name = ref("");
const ready = ref(false);
const busy = ref(false);
const trial = ref<Trial | null>(null);
const dates = ref(["开始", "结束"].map(title => ({ title, day: "", time: "" })));
const labels = ["口味", "价格", "分量", "供应", "卫生"];
const scores = ref([0, 0, 0, 0, 0]);
const promote = ref<boolean | null>(null);
const note = ref("");
const error = ref("");
const done = ref("");
let dish = 0;
let token = "";
let boundary: ReturnType<typeof setTimeout> | undefined;
onUnmounted(() => clearTimeout(boundary));

function followWindow(value: Trial | null) {
  clearTimeout(boundary);
  if (!value) return;
  const limit = value.acceptingFeedback ? value.endAt : value.startAt;
  const delay = Date.parse(limit.replace(" ", "T") + "+08:00") - Date.now();
  if (delay > 0 && delay < 2147483000) {
    boundary = setTimeout(() => { if (!done.value) void load(); }, delay + 250);
  }
}

onLoad((query) => {
  dish = Number(query?.id);
  token = auth.token;
  name.value = query?.name || "";
});
onShow(() => { if (!done.value) void load(); });

async function run(action: () => Promise<void>) {
  if (busy.value) return;
  if (!token || token !== auth.token || !Number.isSafeInteger(dish) || dish <= 0) {
    ready.value = false;
    error.value = "请返回并重新打开试供页面";
    return;
  }
  error.value = "";
  busy.value = true;
  try {
    await action();
  } catch (e) {
    error.value = e instanceof Error ? e.message : "操作失败，请重试";
  } finally {
    busy.value = false;
  }
}

function load() {
  return run(async () => {
    ready.value = false;
    const next = await currentTrial(dish);
    if (next?.trialId !== trial.value?.trialId) {
      scores.value = [0, 0, 0, 0, 0];
      promote.value = null;
      note.value = "";
    }
    if (auth.token !== token) throw new Error("登录状态已变化，请重新进入");
    trial.value = next;
    followWindow(next);
    ready.value = true;
  });
}

function start() {
  return run(async () => {
    if (dates.value.some(d => !d.day || !d.time)) throw new Error("请选择起止日期和时间");
    const [from, to] = dates.value.map(d => d.day + " " + d.time + ":00");
    const hours = (Date.parse(to.replace(" ", "T") + "+08:00") - Date.parse(from.replace(" ", "T") + "+08:00")) / 3600000;
    if (!(hours >= 24 && hours <= 336)) throw new Error("试供时长须为 24 至 336 小时");
    trial.value = await createTrial(dish, from, to, note.value);
    followWindow(trial.value);
    uni.showToast({ title: "试供已创建" });
  });
}

function confirmEnd() {
  const id = trial.value?.trialId;
  if (!id) return;
  uni.showModal({
    title: "确认提前结束？", content: "仅下架当前档口的这道菜，已有反馈将保留。",
    success: ({ confirm }) => {
      if (confirm) void run(async () => {
        await endTrial(id);
        done.value = "试供已结束，菜品已下架";
      });
    },
  });
}

function submit() {
  return run(async () => {
    if (!trial.value || scores.value.includes(0) || promote.value === null) {
      throw new Error("请完成五项评分并选择是否希望转正");
    }
    await submitTrial(trial.value.trialId, scores.value, promote.value, note.value);
    done.value = "反馈已提交，谢谢参与";
  });
}
</script>

<style scoped>
.trial { display: flex; flex-direction: column; gap: 28rpx; padding: 28rpx; background: white; border-radius: 24rpx; }
.trial button { width: 100%; font-size: 30rpx; }
.rating { display: flex; align-items: center; gap: 12rpx; }
.rating button, .rating picker { flex: 1; padding: 0; }
.rating picker { padding: 18rpx 0; background: #f3f5f6; text-align: center; }
.trial .primary, .rating .chosen { background: #166348; color: white; }
textarea { width: 100%; background: #f6f8f7; padding: 16rpx; box-sizing: border-box; height: 180rpx; }
.error { color: #a52424; }
</style>
