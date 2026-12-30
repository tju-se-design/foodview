const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const { EventEmitter } = require("node:events");
const ts = require("typescript");
const vue = require("vue");

function page(name, expose, overrides = {}) {
  const store = vue.reactive({ token: "student-a", role: "STUDENT", get isLoggedIn() { return Boolean(this.token); } });
  const hooks = {};
  const calls = [];
  class ApiError extends Error { constructor(code) { super("请求失败"); this.code = code; } }
  const feedback = {
    problemOptions: [{ value: "OTHER", label: "其他" }, { value: "HYGIENE", label: "卫生" }],
    ticketStatusLabels: { PENDING: "待受理", ACCEPTED: "已受理" },
    submitReview: async () => ({ reviewId: 1, ticketId: null }),
    listMyFeedback: async () => ({ records: [], total: 0, page: 1 }),
    ...overrides.feedback,
  };
  const dish = {
    getDish: async () => ({ stallDishId: 41, dishArchiveId: 21, dishName: "黄焖鸡" }),
    listPublicDishReviews: async () => ({ records: [], total: 0, page: 1 }),
    ...overrides.dish,
  };
  const deps = {
    vue,
    "@/stores/auth": { useAuthStore: () => store },
    "@/api/feedback": feedback,
    "@/api/dish": dish,
    "@/request": { ApiError },
    "@/utils/catalog": { parsePrice: (value) => Number(value) * 100 },
    "./components/FvRatingSummary.vue": {},
    "@dcloudio/uni-app": Object.fromEntries(["onHide", "onLoad", "onShow", "onUnload"].map((name) => [name, (fn) => { hooks[name] = fn; }])),
  };
  const events = overrides.events ?? new EventEmitter();
  const uni = {
    ...Object.fromEntries(["navigateTo", "navigateBack", "redirectTo"].map((method) => [method, (options) => calls.push([method, options.url])])),
    $on: (name, handler) => events.on(name, handler),
    $off: (name, handler) => events.off(name, handler),
    $emit: (name, data) => events.emit(name, data),
  };
  const file = require.resolve("../src/pages/" + name + ".vue");
  const script = fs.readFileSync(file, "utf8").split('<script setup lang="ts">')[1].split("</script>")[0];
  const js = ts.transpile(script + "\nexport { " + expose + " };", { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS });
  const exports = {};
  new Function("require", "exports", "uni", "getCurrentPages", js)((key) => deps[key], exports, uni, () => []);
  hooks.onLoad?.({ id: "41", ...overrides.options });
  return { ...exports, store, hooks, calls, feedback, dish, ApiError, events };
}

async function review(overrides) {
  const p = page("feedback/review", "scores,content,problems,error,created,duplicate,dishError,submitting,submit,loadDish", overrides);
  await p.loadDish();
  Object.keys(p.scores).forEach((key) => { p.scores[key] = 4; });
  return p;
}

const tick = () => new Promise(setImmediate);

test("all five integer ratings are required before sending", async () => {
  let count = 0;
  const p = await review({ feedback: { submitReview: async () => { count++; } } });
  for (const value of [0, 6, 2.5]) {
    p.scores.tasteScore = value;
    await p.submit();
    assert.match(p.error.value, /全部五项评分/);
  }
  assert.equal(count, 0);
});

test("OTHER requires text and Unicode length uses code points", async () => {
  let count = 0;
  const p = await review({ feedback: { submitReview: async () => { count++; return { reviewId: 1 }; } } });
  p.problems.value = ["OTHER"];
  p.content.value = "  ";
  await p.submit();
  assert.match(p.error.value, /填写文字说明/);
  p.content.value = "🍜".repeat(1001);
  await p.submit();
  assert.match(p.error.value, /不能超过 1000/);
  assert.equal(count, 0);
  p.content.value = "🍜".repeat(1000);
  await p.submit();
  assert.equal(count, 1);
});

test("only one request can be in flight or follow a confirmed submission", async () => {
  const pending = Promise.withResolvers();
  let count = 0;
  let body;
  const p = await review({ feedback: { submitReview: (input) => { count++; body = input; return pending.promise; } } });
  p.problems.value = ["HYGIENE", "OTHER"];
  p.content.value = "说明";
  const first = p.submit();
  await p.submit();
  assert.equal(count, 1);
  assert.equal(body.stallDishId, 41);
  assert.deepEqual(body.problemTypes, ["HYGIENE", "OTHER"]);
  assert.equal("studentId" in body, false);
  pending.resolve({ reviewId: 1, ticketId: 2, ticketStatus: "PENDING" });
  await first;
  await p.submit();
  assert.equal(count, 1);
  assert.equal(p.created.value.ticketStatus, "PENDING");
});

for (const identity of ["visitor", "staff"]) {
  test(identity + " cannot submit even through a direct page entry", async () => {
    let count = 0;
    const p = await review({ feedback: { submitReview: async () => { count++; } } });
    if (identity === "visitor") p.store.token = "";
    else p.store.role = "STALL_STAFF";
    await p.submit();
    assert.equal(count, 0);
  });
}

test("duplicate conflict preserves form and blocks another submission", async () => {
  const p = await review();
  p.feedback.submitReview = async () => { throw new p.ApiError(3001); };
  p.content.value = "原说明";
  await p.submit();
  assert.equal(p.duplicate.value, true);
  assert.equal(p.content.value, "原说明");
  assert.match(p.error.value, /今天已评价/);
});

test("downlisting during submit closes the form; network errors remain retryable", async () => {
  const p = await review();
  p.feedback.submitReview = async () => { throw new p.ApiError(-1); };
  await p.submit();
  assert.match(p.error.value, /结果暂不确定/);
  assert.equal(p.submitting.value, false);
  p.feedback.submitReview = async () => { throw new p.ApiError(2003); };
  await p.submit();
  assert.match(p.dishError.value, /已下架/);
});

for (const event of ["switch", "unload"]) {
  test("late submission after " + event + " cannot populate success", async () => {
    const pending = Promise.withResolvers();
    const p = await review({ feedback: { submitReview: () => pending.promise } });
    const request = p.submit();
    if (event === "switch") p.store.token = "student-b";
    else p.hooks.onUnload();
    pending.resolve({ reviewId: 1, ticketId: 2 });
    await request;
    assert.equal(p.created.value, undefined);
    if (event === "switch") assert.equal(p.scores.tasteScore, 0);
  });
}

function mine(overrides) {
  return page("feedback/mine", "records,total,page,statusIndex,loading,error,loadPage,changeStatus", overrides);
}

const ticket = (id) => ({ ticketId: id, status: "PENDING" });

test("my feedback paginates, deduplicates and retains records on page-two errors", async () => {
  const p = mine({ feedback: { listMyFeedback: async (page) => ({ records: page === 1 ? [ticket(1)] : [ticket(1), ticket(2)], total: 2, page }) } });
  await p.loadPage(1);
  await p.loadPage(2);
  assert.deepEqual(p.records.value.map((x) => x.ticketId), [1, 2]);
  p.feedback.listMyFeedback = async () => { throw new Error("网络中断"); };
  await p.loadPage(3);
  assert.equal(p.records.value.length, 2);
  assert.equal(p.error.value, "网络中断");
});

test("status changes ignore a slow response for the previous filter", async () => {
  const old = Promise.withResolvers();
  const p = mine({ feedback: { listMyFeedback: (page, status) => status ? Promise.resolve({ records: [ticket(2)], total: 1, page }) : old.promise } });
  const request = p.loadPage(1);
  p.changeStatus({ detail: { value: "1" } });
  await tick();
  old.resolve({ records: [ticket(1)], total: 1, page: 1 });
  await request;
  assert.deepEqual(p.records.value.map((x) => x.ticketId), [2]);
});

test("logout clears tickets immediately and ignores an old account response", async () => {
  const pending = Promise.withResolvers();
  const p = mine({ feedback: { listMyFeedback: () => pending.promise } });
  p.records.value = [ticket(9)];
  const request = p.loadPage(1);
  p.store.token = "";
  assert.equal(p.records.value.length, 0);
  pending.resolve({ records: [ticket(1)], total: 1, page: 1 });
  await request;
  assert.equal(p.records.value.length, 0);
  assert.equal(p.loading.value, false);
});

test("my feedback retries its initial failed request", async () => {
  const p = mine({ feedback: { listMyFeedback: async () => { throw new Error("超时"); } } });
  await p.loadPage(1);
  assert.equal(p.error.value, "超时");
  p.feedback.listMyFeedback = async () => ({ records: [ticket(1)], total: 1, page: 1 });
  await p.loadPage(1);
  assert.equal(p.error.value, "");
  assert.equal(p.records.value.length, 1);
});

test("detail refresh restarts reviews and discards the old page response", async () => {
  const old = Promise.withResolvers();
  let requests = 0;
  const p = page("dish/detail", "dish,reviews,reviewsPage,load", {
    dish: { listPublicDishReviews: () => ++requests === 1 ? old.promise : Promise.resolve({ records: [{ content: "新评价" }], total: 1, page: 1 }) },
  });
  await p.load();
  p.reviewsPage.value = 3;
  p.hooks.onShow();
  await tick();
  old.resolve({ records: [{ content: "旧评价" }], total: 1, page: 1 });
  await tick();
  assert.equal(p.reviewsPage.value, 1);
  assert.deepEqual(p.reviews.value.map((x) => x.content), ["新评价"]);
  assert.equal(requests, 2);
});

function search(overrides) {
  return page("dish/search", "keyword,minPrice,maxPrice,sortIndex,results,total,page,error,scoresError,startSearch,loadPage,refreshScores", overrides);
}

const scores = (value) => ({ taste: value, price: value, portion: value, supply: value, hygiene: value });
const card = (id, archiveId, value) => ({ stallDishId: id, dishArchiveId: archiveId, avgScores: scores(value) });
const reviewCreated = (p) => p.events.emit("foodview:review-created", { dishArchiveId: 21, stallDishId: 41 });

async function startSearch(p) {
  p.keyword.value = "黄焖鸡";
  p.startSearch();
  await tick();
}

test("successful review refreshes all archive cards on return without resetting filters or pagination", async () => {
  let queries = 0;
  let reads = 0;
  const p = search({
    options: { canteenId: "3" },
    dish: {
      searchDishes: async (filters, page) => {
        queries++;
        assert.deepEqual(filters, { keyword: "黄焖鸡", canteenId: 3, minPriceCents: 1200, maxPriceCents: 1600, sort: "PRICE_ASC" });
        return { records: page === 1 ? [card(41, 21, 5), card(43, 22, 4)] : [card(42, 21, 5)], total: 3, page };
      },
      getDish: async () => { reads++; return card(41, 21, 3); },
    },
  });
  p.minPrice.value = "12";
  p.maxPrice.value = "16";
  p.sortIndex.value = 1;
  p.hooks.onShow();
  await startSearch(p);
  await p.loadPage(2);
  p.hooks.onHide();
  const r = await review({ events: p.events });
  await r.submit();
  assert.equal(reads, 0);
  p.hooks.onShow();
  await tick();
  assert.deepEqual(p.results.value.map((x) => [x.stallDishId, x.avgScores.taste]), [[41, 3], [43, 4], [42, 3]]);
  assert.equal(p.page.value, 2);
  assert.equal(p.total.value, 3);
  assert.equal(p.keyword.value, "黄焖鸡");
  assert.equal(p.minPrice.value, "12");
  assert.equal(p.maxPrice.value, "16");
  assert.equal(p.sortIndex.value, 1);
  assert.equal(queries, 2);
  assert.equal(reads, 1);
  assert.deepEqual(p.calls, []);
  p.hooks.onShow();
  await tick();
  assert.equal(reads, 1);
  p.hooks.onUnload();
  assert.equal(p.events.listenerCount("foodview:review-created"), 0);
});

test("supply conflict preserves the review form and never emits a rating change", async () => {
  const p = await review();
  let changes = 0;
  p.events.on("foodview:review-created", () => changes++);
  p.feedback.submitReview = async () => { throw new p.ApiError(409); };
  p.content.value = "保留说明";
  await p.submit();
  assert.equal(p.created.value, undefined);
  assert.equal(p.duplicate.value, false);
  assert.equal(p.content.value, "保留说明");
  assert.equal(p.submitting.value, false);
  assert.equal(changes, 0);
});

test("a late confirmed submission still invalidates public scores after leaving the form", async () => {
  const pending = Promise.withResolvers();
  const p = await review({ feedback: { submitReview: () => pending.promise } });
  const changes = [];
  p.events.on("foodview:review-created", (change) => changes.push(change));
  const request = p.submit();
  p.hooks.onUnload();
  pending.resolve({ reviewId: 1 });
  await request;
  assert.equal(p.created.value, undefined);
  assert.deepEqual(changes, [{ dishArchiveId: 21, stallDishId: 41 }]);
});

test("a pre-submission pagination response cannot append old archive scores", async () => {
  const oldPage = Promise.withResolvers();
  const p = search({ dish: {
    searchDishes: async (_, page) => page === 1 ? { records: [card(41, 21, 5)], total: 3, page } : oldPage.promise,
    getDish: async () => card(41, 21, 3),
  } });
  p.hooks.onShow();
  await startSearch(p);
  const request = p.loadPage(2);
  reviewCreated(p);
  await tick();
  oldPage.resolve({ records: [card(42, 21, 5), card(43, 22, 4)], total: 3, page: 2 });
  await request;
  assert.deepEqual(p.results.value.map((x) => x.avgScores.taste), [3, 3, 4]);
});

test("pagination requested after a review keeps newer server scores", async () => {
  const p = search({ dish: {
    searchDishes: async (_, page) => ({ records: [card(page === 1 ? 41 : 42, 21, page === 1 ? 5 : 2)], total: 2, page }),
    getDish: async () => card(41, 21, 3),
  } });
  p.hooks.onShow();
  await startSearch(p);
  reviewCreated(p);
  await tick();
  await p.loadPage(2);
  assert.deepEqual(p.results.value.map((x) => x.avgScores.taste), [3, 2]);
});

test("a slow score refresh updates older cards but preserves a newer pagination response", async () => {
  const old = Promise.withResolvers();
  const p = search({ dish: {
    searchDishes: async (_, page) => ({ records: [card(page === 1 ? 41 : 42, 21, page === 1 ? 5 : 2)], total: 2, page }),
    getDish: () => old.promise,
  } });
  p.hooks.onShow();
  await startSearch(p);
  reviewCreated(p);
  await p.loadPage(2);
  old.resolve(card(41, 21, 3));
  await tick();
  assert.deepEqual(p.results.value.map((x) => x.avgScores.taste), [3, 2]);
});

test("a pre-submission page arriving before its score refresh is also updated", async () => {
  const oldPage = Promise.withResolvers();
  const refresh = Promise.withResolvers();
  const p = search({ dish: {
    searchDishes: async (_, page) => page === 1 ? { records: [card(41, 21, 5)], total: 2, page } : oldPage.promise,
    getDish: () => refresh.promise,
  } });
  p.hooks.onShow();
  await startSearch(p);
  const request = p.loadPage(2);
  reviewCreated(p);
  oldPage.resolve({ records: [card(42, 21, 5)], total: 2, page: 2 });
  await request;
  refresh.resolve(card(41, 21, 3));
  await tick();
  assert.deepEqual(p.results.value.map((x) => x.avgScores.taste), [3, 3]);
});

test("newer score changes supersede an in-flight refresh", async () => {
  const old = Promise.withResolvers();
  let reads = 0;
  const p = search({ dish: {
    searchDishes: async () => ({ records: [card(41, 21, 5)], total: 1, page: 1 }),
    getDish: () => ++reads === 1 ? old.promise : Promise.resolve(card(41, 21, 2)),
  } });
  p.hooks.onShow();
  await startSearch(p);
  reviewCreated(p);
  reviewCreated(p);
  await tick();
  old.resolve(card(41, 21, 3));
  await tick();
  assert.equal(p.results.value[0].avgScores.taste, 2);
  assert.equal(reads, 2);
});

test("a new query or unloading prevents an old score refresh from changing results", async () => {
  for (const action of ["query", "unload"]) {
    const old = Promise.withResolvers();
    const p = search({ dish: {
      searchDishes: async () => ({ records: [card(41, 21, 5)], total: 1, page: 1 }),
      getDish: () => old.promise,
    } });
    p.hooks.onShow();
    await startSearch(p);
    reviewCreated(p);
    if (action === "query") await startSearch(p);
    else p.hooks.onUnload();
    old.resolve(card(41, 21, 3));
    await tick();
    assert.equal(p.results.value[0].avgScores.taste, 5);
    assert.equal(p.scoresError.value, "");
  }
});

test("failed score refresh retains the list and can be retried without repeating the query", async () => {
  let queries = 0;
  const p = search({ dish: {
    searchDishes: async () => { queries++; return { records: [card(41, 21, 5)], total: 1, page: 1 }; },
    getDish: async () => { throw new Error("网络中断"); },
  } });
  p.hooks.onShow();
  await startSearch(p);
  reviewCreated(p);
  await tick();
  assert.match(p.scoresError.value, /原搜索结果已保留/);
  assert.equal(p.results.value[0].avgScores.taste, 5);
  p.dish.getDish = async () => card(41, 21, 3);
  await p.refreshScores();
  assert.equal(p.scoresError.value, "");
  assert.equal(p.results.value[0].avgScores.taste, 3);
  assert.equal(queries, 1);
});
