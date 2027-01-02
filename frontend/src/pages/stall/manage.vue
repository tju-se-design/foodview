<template>
  <view class="fv-catalog">
    <text class="fv-catalog-title">档口管理</text>
    <text v-if="error" class="fv-error">{{ error }}</text>
    <text v-if="busy" class="fv-muted">正在处理…</text>
    <view v-if="!authorized" class="fv-card">
      <text class="fv-muted">请登录档口员工或食堂管理员账号。</text>
      <button class="fv-action" @click="openLogin">去登录</button>
    </view>
    <text v-else-if="account?.mustChangePassword" class="fv-muted">请在首页修改初始密码后再维护档口。</text>
    <template v-else>
      <template v-if="isAdmin">
        <view class="fv-card">
          <picker :range="stallNames" :value="stallIndex" :disabled="busy || !stalls.length" @change="chooseStall">
            <view class="fv-field">{{ activeStall ? `当前档口 · ${activeStall.name}` : "请选择档口" }}</view>
          </picker>
          <button class="fv-action" :disabled="busy" @click="editStall(false)">新增档口</button>
          <button v-if="activeStall" class="fv-action" :disabled="busy" @click="editStall(true)">编辑当前档口</button>
        </view>
        <view v-if="showStallForm" class="fv-card">
          <text class="fv-section-title">{{ editingStall ? "编辑档口" : "新增档口" }}</text>
          <text class="fv-label">档口名称</text>
          <input v-model="stallForm.name" class="fv-field" maxlength="64" placeholder="档口名称" />
          <text class="fv-label">档口位置</text>
          <input v-model="stallForm.floorLocation" class="fv-field" maxlength="64" placeholder="档口位置" />
          <text class="fv-label">开放时间</text>
          <input v-model="stallForm.openHours" class="fv-field" maxlength="128" placeholder="开放时间" />
          <button v-if="editingStall" class="fv-action" :disabled="busy" @click="toggleStall">
            档口状态 · {{ stallForm.status === "ACTIVE" ? "已启用（点击停用）" : "已停用（点击启用）" }}
          </button>
          <button class="fv-primary" :disabled="busy" @click="saveStall">保存档口</button>
          <button class="fv-action" :disabled="busy" @click="showStallForm = false">取消</button>
        </view>
      </template>

      <template v-if="stallId">
        <text class="fv-section-title">档口菜品</text>
        <text v-if="!dishes.length && !busy && !error" class="fv-muted">暂无档口菜品</text>
        <button v-if="isAdmin" class="fv-primary" :disabled="busy" @click="showAddDish = !showAddDish">
          {{ showAddDish ? "收起上架表单" : "上架新菜品" }}
        </button>
        <view v-if="showAddDish && isAdmin" class="fv-card">
          <text class="fv-label">菜名</text>
          <input v-model="newDish.name" class="fv-field" maxlength="64" placeholder="菜名" @input="clearArchives" />
          <button class="fv-action" :disabled="busy" @click="lookUpArchives">查找已有菜品档案</button>
          <text v-if="archivePage && !archiveOptions.length" class="fv-muted">未找到相近档案，可新建。</text>
          <button v-for="archive in archiveOptions" :key="archive.id" class="fv-action" :disabled="busy"
            @click="chosenArchive = archive.id">
            {{ chosenArchive === archive.id ? "已选 · " : "" }}{{ archive.dishName }} · {{ archive.category }}
          </button>
          <button v-if="archiveHasMore" class="fv-action" :disabled="busy" @click="loadArchives(archivePage + 1)">
            加载更多档案
          </button>
          <button v-if="chosenArchive" class="fv-action" :disabled="busy" @click="chosenArchive = undefined">
            改为新建档案
          </button>
          <template v-if="!chosenArchive">
            <text class="fv-label">品类</text>
            <input v-model="newDish.category" class="fv-field" maxlength="32" placeholder="品类" />
            <text class="fv-label">菜品简介（选填）</text>
            <textarea v-model="newDish.description" class="fv-field" maxlength="500" placeholder="菜品简介" />
          </template>
          <text class="fv-label">价格（元）</text>
          <input v-model="newDish.price" class="fv-field" type="digit" placeholder="0.00" />
          <button class="fv-primary" :disabled="busy" @click="saveDish">确认上架</button>
        </view>

        <view v-for="dish in dishes" :key="dish.stallDishId" class="fv-card">
          <view class="fv-row">
            <text class="fv-label">{{ dish.dishName }}</text>
            <text class="fv-price">{{ priceLabel(dish.priceCents) }}</text>
          </view>
          <text class="fv-muted">{{ supplyLabel(dish) }}</text>
          <button v-if="isAdmin" class="fv-action" :disabled="busy" @click="openTrial(dish)">
            {{ dish.supplyStatus === "TRIAL_LIMITED" ? "管理试供" : "发起试供" }}
          </button>
          <button v-if="isAdmin" class="fv-action" :disabled="busy || dish.supplyStatus === 'TRIAL_LIMITED'"
            @click="toggleListing(dish)">
            {{ dish.listingStatus === "LISTED" ? "下架" : "重新上架" }}
          </button>
          <button v-if="dish.listingStatus === 'LISTED'" class="fv-action" :disabled="busy" @click="editDish(dish)">
            {{ editingDishId === dish.stallDishId ? "收起维护" : "改价与供应维护" }}
          </button>
          <view v-if="editingDishId === dish.stallDishId && dish.listingStatus === 'LISTED'">
            <text class="fv-label">新价格（元）</text>
            <input v-model="editPrice" class="fv-field" type="digit" placeholder="0.00" />
            <button class="fv-primary" :disabled="busy" @click="savePrice(dish)">更新价格</button>
            <template v-if="dish.supplyStatus !== 'TRIAL_LIMITED'">
              <text class="fv-label">供应状态</text>
              <picker :range="supplyOptions" :value="supplyIndex" :disabled="busy" @change="chooseSupply">
                <view class="fv-field">{{ supplyOptions[supplyIndex] }}</view>
              </picker>
              <template v-if="supplyKinds[supplyIndex] === 'REGULAR_LIMITED'">
                <text class="fv-label">开始日期与时间</text>
                <picker mode="date" :value="startDate" @change="chooseStartDate">
                  <view class="fv-field">{{ startDate || "开始日期" }}</view>
                </picker>
                <picker mode="time" :value="startTime" @change="chooseStartTime">
                  <view class="fv-field">{{ startTime || "开始时间" }}</view>
                </picker>
                <text class="fv-label">结束日期与时间</text>
                <picker mode="date" :value="endDate" @change="chooseEndDate">
                  <view class="fv-field">{{ endDate || "结束日期" }}</view>
                </picker>
                <picker mode="time" :value="endTime" @change="chooseEndTime">
                  <view class="fv-field">{{ endTime || "结束时间" }}</view>
                </picker>
              </template>
              <button class="fv-primary" :disabled="busy" @click="saveSupply(dish)">更新供应</button>
            </template>
          </view>
        </view>
        <button class="fv-action" :disabled="busy" @click="loadWorkspace">刷新档口数据</button>
      </template>
    </template>
  </view>
</template>

<script setup lang="ts">
import { onShow } from "@dcloudio/uni-app";
import { computed, reactive, ref, watch } from "vue";
import {
  createDish, findArchives, listManagedDishes, updateListing, updatePrice, updateSupply,
  type Dish, type DishArchive, type RegularSupply,
} from "@/api/dish";
import { createStall, listManagedStalls, updateStall, type Stall, type StallForm } from "@/api/shop";
import { useAuthStore } from "@/stores/auth";
import { parsePrice, priceLabel, supplyLabel, supplyLabels } from "@/utils/catalog";

const auth = useAuthStore();
const account = computed(() => auth.account);
const isAdmin = computed(() => auth.isLoggedIn && auth.role === "CANTEEN_ADMIN");
const authorized = computed(() => isAdmin.value || (auth.isLoggedIn && auth.role === "STALL_STAFF"));
const stalls = ref<Stall[]>([]);
const stallIndex = ref(0);
const activeStall = computed(() => stalls.value[stallIndex.value]);
const stallNames = computed(() => stalls.value.map((stall) => stall.name));
const stallId = computed(() => isAdmin.value ? activeStall.value?.id : account.value?.boundStallId);
const dishes = ref<Dish[]>([]);
const busy = ref(false);
const error = ref("");
const showStallForm = ref(false);
const editingStall = ref(false);
const stallForm = reactive<StallForm & { status: Stall["status"] }>({
  name: "", floorLocation: "", openHours: "", status: "ACTIVE",
});
const showAddDish = ref(false);
const newDish = reactive({ name: "", category: "", description: "", price: "" });
const archiveOptions = ref<DishArchive[]>([]);
const archivePage = ref(0);
const archiveHasMore = ref(false);
let archiveSearchVersion = 0;
const chosenArchive = ref<number>();
const editingDishId = ref<number>();
const editPrice = ref("");
const supplyKinds: RegularSupply[] = ["AVAILABLE", "SOLD_OUT", "REGULAR_LIMITED"];
const supplyOptions = supplyKinds.map((status) => supplyLabels[status]);
const supplyIndex = ref(0);
const startDate = ref("");
const startTime = ref("");
const endDate = ref("");
const endTime = ref("");

watch(() => auth.token, () => {
  stalls.value = [];
  stallIndex.value = 0;
  resetStallWorkspace();
  void loadWorkspace();
}, { immediate: true });

async function run(task: (token: string) => Promise<void>) {
  if (busy.value || !authorized.value || account.value?.mustChangePassword) {
    return;
  }
  const token = auth.token;
  error.value = "";
  busy.value = true;
  try {
    await task(token);
  } catch (cause) {
    if (token === auth.token) {
      error.value = (cause as Error).message;
      uni.showToast({ title: error.value, icon: "none" });
    }
  } finally {
    busy.value = false;
    if (token !== auth.token) {
      void loadWorkspace();
    }
  }
}

async function refreshDishes(id: number | null | undefined, token: string) {
  if (token !== auth.token || id !== stallId.value) {
    return;
  }
  const data = id ? await listManagedDishes(id) : [];
  if (token === auth.token && id === stallId.value) {
    dishes.value = data;
  }
}

async function refreshStalls(preferred: number | undefined, token: string) {
  const canteenId = account.value?.boundCanteenId;
  const data = canteenId ? await listManagedStalls(canteenId) : [];
  if (token === auth.token) {
    selectStall(data, preferred);
  }
}

function selectStall(data: Stall[], preferred: number | undefined) {
  const index = Math.max(data.findIndex((stall) => stall.id === preferred), 0);
  if (data[index]?.id !== activeStall.value?.id) {
    resetStallWorkspace();
  }
  stalls.value = data;
  stallIndex.value = index;
}

function resetStallWorkspace() {
  dishes.value = [];
  showStallForm.value = false;
  editingDishId.value = undefined;
  editPrice.value = "";
  supplyIndex.value = 0;
  startDate.value = "";
  startTime.value = "";
  endDate.value = "";
  endTime.value = "";
  resetNewDish();
}

function resetNewDish() {
  showAddDish.value = false;
  Object.assign(newDish, { name: "", category: "", description: "", price: "" });
  clearArchives();
}

let returningFromTrial = false;
function openTrial(dish: Dish) {
  uni.navigateTo({
    url: "/pages/trials/index?id=" + dish.stallDishId + "&name=" + encodeURIComponent(dish.dishName),
    success: () => { returningFromTrial = true; },
  });
}

onShow(() => {
  if (returningFromTrial) {
    returningFromTrial = false;
    void run((token) => refreshDishes(stallId.value, token));
  }
});

function loadWorkspace() {
  return run(async (token) => {
    if (isAdmin.value) {
      await refreshStalls(activeStall.value?.id, token);
    }
    if (token === auth.token) {
      await refreshDishes(stallId.value, token);
    }
  });
}

function chooseStall(event: { detail: { value: unknown } }) {
  if (busy.value) {
    return;
  }
  const selected = stalls.value[Number(event.detail.value)];
  if (!selected || selected.id === stallId.value) {
    return;
  }
  selectStall(stalls.value, selected.id);
  void run((token) => refreshDishes(selected.id, token));
}

function editStall(existing: boolean) {
  editingStall.value = existing;
  const stall = existing ? activeStall.value : undefined;
  Object.assign(stallForm, {
    name: stall?.name ?? "", floorLocation: stall?.floorLocation ?? "",
    openHours: stall?.openHours ?? "", status: stall?.status ?? "ACTIVE",
  });
  showStallForm.value = true;
}

function toggleStall() {
  stallForm.status = stallForm.status === "ACTIVE" ? "INACTIVE" : "ACTIVE";
}

function saveStall() {
  const canteenId = account.value?.boundCanteenId;
  const current = editingStall.value ? activeStall.value : undefined;
  if (!canteenId || !stallForm.name.trim()) {
    uni.showToast({ title: "请填写档口名称", icon: "none" });
    return;
  }
  void run(async (token) => {
    const saved = current
      ? await updateStall(current.id, { ...stallForm })
      : await createStall(canteenId, {
        name: stallForm.name, floorLocation: stallForm.floorLocation, openHours: stallForm.openHours,
      });
    if (token === auth.token) {
      showStallForm.value = false;
      const updated = current
        ? stalls.value.map((stall) => stall.id === saved.id ? saved : stall)
        : [...stalls.value, saved];
      selectStall(updated, saved.id);
      await refreshDishes(saved.id, token);
    }
  });
}

function clearArchives() {
  archiveSearchVersion += 1;
  chosenArchive.value = undefined;
  archivePage.value = 0;
  archiveHasMore.value = false;
  archiveOptions.value = [];
}

function lookUpArchives() {
  if (busy.value) {
    return;
  }
  clearArchives();
  loadArchives(1);
}

function loadArchives(page: number) {
  const keyword = newDish.name.trim();
  if (!keyword) {
    uni.showToast({ title: "请先输入菜名", icon: "none" });
    return;
  }
  const version = archiveSearchVersion;
  void run(async (token) => {
    const results = await findArchives(keyword, page);
    if (token === auth.token && version === archiveSearchVersion) {
      const existing = new Set(archiveOptions.value.map((archive) => archive.id));
      archiveOptions.value = [...archiveOptions.value, ...results.records.filter((archive) => !existing.has(archive.id))];
      archivePage.value = results.page;
      archiveHasMore.value = results.page * results.size < results.total;
    }
  });
}

function saveDish() {
  const id = stallId.value;
  const priceCents = parsePrice(newDish.price);
  if (!id || priceCents === null || (!chosenArchive.value && (!newDish.name.trim() || !newDish.category.trim()))) {
    uni.showToast({ title: "请选择档案或填写菜名与品类，价格须大于零", icon: "none" });
    return;
  }
  const archive = chosenArchive.value
    ? { dishArchiveId: chosenArchive.value }
    : { dishName: newDish.name, category: newDish.category, description: newDish.description };
  void run(async (token) => {
    await createDish(id, { ...archive, priceCents });
    if (token === auth.token) {
      resetNewDish();
      await refreshDishes(id, token);
    }
  });
}

function toggleListing(dish: Dish) {
  const listing = dish.listingStatus === "LISTED" ? "OFF_SHELF" : "LISTED";
  const id = stallId.value;
  void run(async (token) => {
    await updateListing(dish.stallDishId, listing);
    if (token === auth.token) {
      editingDishId.value = undefined;
      await refreshDishes(id, token);
    }
  });
}

function editDish(dish: Dish) {
  if (editingDishId.value === dish.stallDishId) {
    editingDishId.value = undefined;
    return;
  }
  editingDishId.value = dish.stallDishId;
  editPrice.value = (dish.priceCents / 100).toFixed(2);
  supplyIndex.value = Math.max(supplyKinds.findIndex((status) => status === dish.supplyStatus), 0);
  startDate.value = dish.limitedStartAt?.slice(0, 10) ?? "";
  startTime.value = dish.limitedStartAt?.slice(11, 16) ?? "";
  endDate.value = dish.limitedEndAt?.slice(0, 10) ?? "";
  endTime.value = dish.limitedEndAt?.slice(11, 16) ?? "";
}

function chooseSupply(event: { detail: { value: unknown } }) {
  supplyIndex.value = Number(event.detail.value);
}

function chooseStartDate(event: { detail: { value: unknown } }) {
  startDate.value = String(event.detail.value);
}

function chooseStartTime(event: { detail: { value: unknown } }) {
  startTime.value = String(event.detail.value);
}

function chooseEndDate(event: { detail: { value: unknown } }) {
  endDate.value = String(event.detail.value);
}

function chooseEndTime(event: { detail: { value: unknown } }) {
  endTime.value = String(event.detail.value);
}

function savePrice(dish: Dish) {
  const id = stallId.value;
  const cents = parsePrice(editPrice.value);
  if (cents === null) {
    uni.showToast({ title: "请输入大于零的价格，最多两位小数", icon: "none" });
    return;
  }
  void run(async (token) => {
    await updatePrice(dish.stallDishId, cents);
    await refreshDishes(id, token);
  });
}

function saveSupply(dish: Dish) {
  const id = stallId.value;
  const status = supplyKinds[supplyIndex.value];
  const limited = status === "REGULAR_LIMITED";
  const start = limited ? `${startDate.value} ${startTime.value}:00` : undefined;
  const end = limited ? `${endDate.value} ${endTime.value}:00` : undefined;
  if (limited && (!startDate.value || !startTime.value || !endDate.value || !endTime.value || (start && end && start >= end))) {
    uni.showToast({ title: "限时供应的开始时间须早于结束时间", icon: "none" });
    return;
  }
  void run(async (token) => {
    await updateSupply(dish.stallDishId, status, start, end);
    await refreshDishes(id, token);
  });
}

function openLogin() {
  uni.navigateTo({ url: "/pages/account/login" });
}
</script>

<style src="@/styles/catalog.css"></style>
