const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const ts = require("typescript");
const vue = require("vue");

function page(api) {
  const file = require.resolve("../src/pages/co-creation/proposals.vue");
  const script = fs.readFileSync(file, "utf8").split('<script setup lang="ts">')[1].split("</script>")[0];
  const js = ts.transpile(script + "\nexport { name, description, stallIndex, canteens, stalls, selectCanteen, matches, checkFailed, rows, submit, vote, busy };", {
    target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS,
  });
  const auth = vue.reactive({ token: "first", role: "STUDENT" });
  const ui = { auth };
  const deps = {
    vue,
    "@/stores/auth": { useAuthStore: () => auth },
    "@/api/shop": { listCanteens: async () => [], getCanteen: api.getCanteen },
    "@/api/proposals": { matchProposals: async () => [], listProposals: async () => ({ records: [], total: 0 }), ...api },
    "@dcloudio/uni-app": { onShow(fn) { ui.show = fn; } },
  };
  new Function("require", "exports", "uni", js)((key) => deps[key], ui, { showToast() {} });
  return ui;
}

test("切换账号后清空草稿，丢弃旧账号的投票状态", async () => {
  const pending = Promise.withResolvers();
  const ui = page({ listProposals: () => pending.promise });
  ui.name.value = "米线";
  const request = ui.show();
  ui.auth.token = "second";
  await vue.nextTick();
  pending.resolve({ records: [{ id: 1, voted: true }], total: 1 });
  await request;
  assert.equal(ui.name.value, "");
  assert.equal(ui.rows.value.length, 0);
});

test("提交时校验档口，保留失败草稿，成功后清空", async () => {
  const calls = [];
  const ui = page({ async submitProposal(...args) {
    calls.push(args);
    if (calls.length === 1) throw new Error("档口已停用");
  } });
  ui.name.value = " 米线 ";
  ui.description.value = "少辣";
  ui.stallIndex.value = 1;
  await ui.submit();
  assert.equal(calls.length, 0);
  ui.stalls.value = [{ id: 2, name: "面食" }];
  await ui.submit();
  assert.equal(ui.description.value, "少辣");
  ui.stallIndex.value = 0;
  await ui.submit();
  assert.deepEqual(calls, [["米线", "少辣", 2], ["米线", "少辣", undefined]]);
  assert.equal(ui.description.value, "");
});

test("连续点击只发送一次投票请求", async () => {
  const calls = [];
  const ui = page({ setProposalVote(...args) { calls.push(args); } });
  const item = { id: 5, voted: false };
  ui.vote(item);
  ui.vote(item);
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(calls, [[5, true]]);
  assert.equal(ui.busy.value, false);
});

test("跨端重复投票后重新查询，不重复写入", async () => {
  let writes = 0;
  const ui = page({
    async setProposalVote() { writes++; throw new Error("已投过"); },
    async listProposals() { return { records: [{ id: 7, voted: true, voteCount: 3 }], total: 1 }; },
  });
  await ui.vote({ id: 7, voted: false });
  assert.equal(writes, 1);
  assert.equal(ui.rows.value[0].voteCount, 3);
  assert.equal(ui.rows.value[0].voted, true);
});

test("建议提交失败不清空已加载列表", async () => {
  const ui = page({
    async submitProposal() { throw new Error("档口停用"); },
    async listProposals() { return { records: [{ id: 1 }], total: 1 }; },
  });
  await ui.show();
  ui.name.value = "米线";
  ui.description.value = "少辣";
  await ui.submit();
  assert.equal(ui.rows.value[0].id, 1);
  assert.equal(ui.name.value, "米线");
});

test("切换食堂时清空选中档口，忽略旧响应和停用档口", async () => {
  const old = Promise.withResolvers();
  const calls = [];
  const ui = page({
    getCanteen: id => id === 1 ? old.promise : Promise.resolve({ stalls: [
      { id: 21, name: "面食", canteenId: 2, status: "ACTIVE" },
      { id: 22, name: "旧档口", canteenId: 2, status: "INACTIVE" },
    ] }),
    submitProposal: async (...args) => calls.push(args),
  });
  ui.canteens.value = [{ id: 1 }, { id: 2 }];
  const first = ui.selectCanteen(1);
  await ui.selectCanteen(2);
  old.resolve({ stalls: [{ id: 11, canteenId: 1, status: "ACTIVE" }] });
  await first;
  assert.deepEqual(ui.stalls.value.map(s => s.id), [21]);
  ui.stallIndex.value = 1;
  ui.name.value = "面";
  ui.description.value = "清淡";
  await ui.submit();
  assert.deepEqual(calls, [["面", "清淡", 21]]);
  assert.equal(ui.stallIndex.value, 0);
});

test("同名时只展示档案，明确继续才写入一次", async () => {
  let writes = 0;
  const ui = page({
    matchProposals: async () => [{ id: 9, dishName: "面" }],
    submitProposal: async () => { writes++; },
  });
  ui.name.value = "面";
  ui.description.value = "加蛋";
  await ui.submit();
  assert.equal(ui.matches.value[0].id, 9);
  assert.equal(writes, 0);
  await Promise.all([ui.submit(true), ui.submit(true)]);
  assert.equal(writes, 1);
  assert.equal(ui.matches.value.length, 0);
});

test("更改菜名后重新检查，查询失败保留草稿并允许继续", async () => {
  const calls = [];
  const ui = page({
    matchProposals: async name => {
      if (name === "饭") throw new Error("offline");
      return [{ id: 1 }];
    },
    submitProposal: async (...args) => calls.push(args),
  });
  ui.name.value = "面";
  ui.description.value = "加蛋";
  await ui.submit();
  ui.name.value = "饭";
  assert.equal(ui.matches.value.length, 0);
  await ui.submit();
  assert.equal(ui.checkFailed.value, true);
  assert.equal(ui.description.value, "加蛋");
  assert.equal(calls.length, 0);
  await ui.submit(true);
  assert.deepEqual(calls, [["饭", "加蛋", undefined]]);
});

test("同名检查期间切换账号，不提交旧草稿", async () => {
  const pending = Promise.withResolvers();
  let writes = 0;
  const ui = page({ matchProposals: () => pending.promise, submitProposal: async () => { writes++; } });
  ui.name.value = "米线";
  ui.description.value = "加蛋";
  const task = ui.submit();
  ui.auth.token = "second";
  pending.resolve([]);
  await task;
  assert.equal(writes, 0);
  assert.equal(ui.name.value, "");
});
