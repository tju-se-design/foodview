const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const ts = require("typescript");
const vue = require("vue");

function page(api) {
  const file = require.resolve("../src/pages/co-creation/proposals.vue");
  const script = fs.readFileSync(file, "utf8").split('<script setup lang="ts">')[1].split("</script>")[0];
  const js = ts.transpile(script + "\nexport { name, description, stall, rows, submit, vote, busy };", {
    target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS,
  });
  const auth = vue.reactive({ token: "first" });
  const ui = { auth };
  const deps = {
    vue,
    "@/stores/auth": { useAuthStore: () => auth },
    "@/api/proposals": { listProposals: async () => ({ records: [], total: 0 }), ...api },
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
  ui.stall.value = "0";
  await ui.submit();
  assert.equal(calls.length, 0);
  ui.stall.value = "2";
  await ui.submit();
  assert.equal(ui.description.value, "少辣");
  ui.stall.value = "";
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
