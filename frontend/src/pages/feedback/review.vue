<template>
  <view class="fv-catalog">
    <text class="fv-catalog-title">写评价</text>
    <!-- 刷新菜品时保留表单，避免 H5 textarea 在页面激活期间卸载。 -->
    <text v-if="loading && !dish" class="fv-muted">正在读取菜品…</text>
    <view v-else-if="dishError">
      <text class="fv-error">{{ dishError }}</text>
      <button class="fv-action" @click="loadDish">重新加载菜品</button>
    </view>
    <template v-else-if="dish">
      <view class="fv-card">
        <text class="fv-section-title">{{ dish.dishName }}</text>
        <text class="fv-muted">{{ dish.canteenName }} · {{ dish.stallName }}</text>
        <text class="fv-muted">{{ priceLabel(dish.priceCents) }} · {{ supplyLabels[dish.supplyStatus] }}</text>
        <text class="fv-muted">同一档口菜品每天可评价一次。问题反馈将提交给以上档口。</text>
      </view>
      <view v-if="!auth.isLoggedIn" class="fv-card">
        <text class="fv-muted">请先登录学生账号，登录后返回此页。</text>
        <button class="fv-primary" @click="goLogin">去登录</button>
      </view>
      <text v-else-if="auth.role !== 'STUDENT'" class="fv-error">仅学生账号可提交评价</text>
      <view v-else-if="created" class="fv-card" aria-live="polite">
        <text class="fv-section-title">评价已提交</text>
        <text class="fv-muted">{{ created.ticketId ? "问题已建单，当前状态：待受理" : "感谢评价，未创建问题工单" }}</text>
        <button class="fv-primary" @click="returnToDish">返回菜品查看最新评分</button>
        <button v-if="created.ticketId" class="fv-action" @click="openFeedback">查看我的反馈</button>
      </view>
      <view v-else class="fv-card">
        <text class="fv-section-title">五维评分（全部必填）</text>
        <view v-for="dimension in dimensions" :key="dimension.key" class="score-row">
          <text class="fv-label">{{ dimension.label }}：{{ scores[dimension.key] || '未评分' }}</text>
          <view class="score-options" role="group" :aria-label="dimension.label + '评分'">
            <button v-for="star in 5" :key="star" class="score-button" :class="{ selected: scores[dimension.key] === star }"
              role="button" tabindex="0" :aria-label="dimension.label + ' ' + star + ' 星'"
              :aria-pressed="scores[dimension.key] === star" :aria-disabled="submitting || duplicate"
              :disabled="submitting || duplicate" @click="setScore(dimension.key, star)"
              @keydown.enter.prevent="setScore(dimension.key, star)"
              @keydown.space.prevent="setScore(dimension.key, star)">{{ star }} 星</button>
          </view>
        </view>
        <text class="fv-section-title">文字说明（选填）</text>
        <textarea v-model="content" class="fv-field review-content" :maxlength="-1" :disabled="submitting || duplicate"
          aria-label="评价文字说明" placeholder="可以写下体验；选择“其他”问题时须填写说明" />
        <text class="fv-muted">{{ characterCount }} / 1000 字</text>
        <text class="fv-section-title">问题类型（可多选）</text>
        <checkbox-group @change="changeProblems">
          <label v-for="option in problemOptions" :key="option.value" class="problem-option">
            <checkbox :value="option.value" :checked="problems.includes(option.value)" :disabled="submitting || duplicate" />
            <text>{{ option.label }}</text>
          </label>
        </checkbox-group>
        <text class="fv-muted">有问题时只建一张工单；不勾选则仅提交评价。</text>
        <text v-if="error" class="fv-error" role="alert">{{ error }}</text>
        <button class="fv-primary" role="button" tabindex="0" :disabled="submitting || duplicate" :loading="submitting"
          @click="submit" @keydown.enter.prevent="submit" @keydown.space.prevent="submit">
          {{ duplicate ? '今日已评价' : '提交评价' }}
        </button>
        <button v-if="duplicate" class="fv-action" @click="returnToDish">返回菜品</button>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { onLoad, onShow, onUnload } from "@dcloudio/uni-app";
import { getDish, type Dish } from "@/api/dish";
import { problemOptions, submitReview, type CreatedReview, type ProblemType } from "@/api/feedback";
import { ApiError } from "@/request";
import { useAuthStore } from "@/stores/auth";
import { priceLabel, supplyLabels } from "@/utils/catalog";

const auth = useAuthStore();
const dimensions = [
  { key: "tasteScore", label: "口味" },
  { key: "priceScore", label: "价格" },
  { key: "portionScore", label: "分量" },
  { key: "supplyScore", label: "供应" },
  { key: "hygieneScore", label: "卫生" },
] as const;
const scores = reactive({ tasteScore: 0, priceScore: 0, portionScore: 0, supplyScore: 0, hygieneScore: 0 });
const content = ref("");
const characterCount = computed(() => Array.from(content.value).length);
const problems = ref<ProblemType[]>([]);
const dish = ref<Dish>();
const loading = ref(false);
const dishError = ref("");
const error = ref("");
const submitting = ref(false);
const duplicate = ref(false);
const created = ref<CreatedReview>();
let id = 0;
let epoch = 0;
let loadSequence = 0;

watch(() => auth.token, () => {
  epoch += 1;
  dimensions.forEach(({ key }) => { scores[key] = 0; });
  content.value = "";
  problems.value = [];
  created.value = undefined;
  duplicate.value = false;
  error.value = "";
  submitting.value = false;
}, { flush: "sync" });
onLoad((options) => { id = Number(options?.id); });
onShow(() => { void loadDish(); });
onUnload(() => { epoch += 1; loadSequence += 1; });

async function loadDish() {
  const sequence = ++loadSequence;
  dishError.value = "";
  if (!Number.isSafeInteger(id) || id <= 0) {
    dishError.value = "无效的菜品编号，请从菜品详情进入";
    return;
  }
  loading.value = true;
  try {
    const result = await getDish(id);
    if (sequence === loadSequence) dish.value = result;
  } catch (cause) {
    if (sequence === loadSequence) {
      dish.value = undefined;
      dishError.value = cause instanceof ApiError && cause.code === 2003 ? "菜品不存在或已下架，暂不能评价" : (cause as Error).message;
    }
  } finally {
    if (sequence === loadSequence) loading.value = false;
  }
}

function setScore(key: keyof typeof scores, value: number) {
  if (!submitting.value && !duplicate.value) scores[key] = value;
}

function changeProblems(event: { detail: { value: string[] } }) {
  if (submitting.value || duplicate.value) return;
  problems.value = problemOptions.filter((option) => event.detail.value.includes(option.value)).map((option) => option.value);
}

async function submit() {
  if (submitting.value || duplicate.value || created.value || !dish.value || loading.value || dishError.value) return;
  error.value = "";
  if (!auth.isLoggedIn || auth.role !== "STUDENT") {
    error.value = "请使用学生账号登录";
    return;
  }
  if (dimensions.some(({ key }) => !Number.isInteger(scores[key]) || scores[key] < 1 || scores[key] > 5)) {
    error.value = "请完成全部五项评分，每项选择 1 至 5 星";
    return;
  }
  if (Array.from(content.value).length > 1000) {
    error.value = "文字说明不能超过 1000 字";
    return;
  }
  if (problems.value.includes("OTHER") && !content.value.trim()) {
    error.value = "选择其他问题时，请填写文字说明";
    return;
  }
  const current = epoch;
  const dishArchiveId = dish.value.dishArchiveId;
  submitting.value = true;
  try {
    const result = await submitReview({ stallDishId: id, ...scores, content: content.value, problemTypes: [...problems.value] });
    // 离开页面后确认成功的评价也会改变公开评分。
    uni.$emit("foodview:review-created", { dishArchiveId, stallDishId: id });
    if (current === epoch) created.value = result;
  } catch (cause) {
    if (current !== epoch) return;
    if (cause instanceof ApiError && cause.code === 3001) {
      duplicate.value = true;
      error.value = "今天已评价过该档口菜品，请返回详情查看";
    } else if (cause instanceof ApiError && cause.code === 2003) {
      dish.value = undefined;
      dishError.value = "菜品不存在或已下架，未能提交评价";
    } else {
      error.value = cause instanceof ApiError && cause.code === -1
        ? "网络异常，提交结果暂不确定。可返回详情核对后重试；同日重复提交不会重复建单。"
        : (cause as Error).message;
    }
  } finally {
    if (current === epoch) submitting.value = false;
  }
}

function goLogin() {
  uni.navigateTo({ url: "/pages/account/login" });
}

function returnToDish() {
  const pages = getCurrentPages();
  if (pages.length > 1 && pages[pages.length - 2].route === "pages/dish/detail") {
    uni.navigateBack({ fail: () => uni.redirectTo({ url: `/pages/dish/detail?id=${id}` }) });
  } else {
    uni.redirectTo({ url: `/pages/dish/detail?id=${id}` });
  }
}

function openFeedback() {
  uni.navigateTo({ url: "/pages/feedback/mine" });
}
</script>

<style src="@/styles/catalog.css"></style>
<style scoped>
.score-options {
  display: flex;
  gap: 8rpx;
}

.score-button {
  flex: 1;
  margin: 0;
  padding: 0;
  font-size: 25rpx;
}

.selected {
  color: #fff;
  background: #155a46;
}

.review-content {
  min-height: 200rpx;
}

.problem-option {
  display: flex;
  align-items: center;
  margin: 18rpx 0;
  font-size: 28rpx;
}
</style>
