const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const ts = require("typescript");
const vue = require("vue");

function page(role = "STUDENT") {
  const source = fs.readFileSync(require.resolve("../src/pages/trials/index.vue"), "utf8")
    .split('<script setup lang="ts">')[1].split("</script>")[0];
  const code = ts.transpile(source + "\nexport { load, submit, start, scores, promote, dates, done, error };",
    { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020 });
  const auth = { token: "test", role };
  const calls = [];
  const trial = { trialId: 12, acceptingFeedback: true };
  const modules = {
    vue: { ...vue, onUnmounted() {} },
    "@dcloudio/uni-app": { onLoad: fn => fn({ id: "7" }), onShow: () => {} },
    "@/stores/auth": { useAuthStore: () => auth },
    "@/api/trials": {
      currentTrial: async () => role === "STUDENT" ? trial : null,
      submitTrial: async (...args) => { calls.push(args); },
      createTrial: async (...args) => { calls.push(args); return trial; },
    },
  };
  const out = {};
  new Function("require", "exports", "uni", code)(name => modules[name], out, { showToast() {} });
  return { ...out, calls, auth };
}

test("试供反馈须五维齐全，允许不希望转正，连续点击只发送一次", async () => {
  const p = page();
  await p.load();
  await p.submit();
  p.scores.value = [5, 4, 3, 2, 1];
  await p.submit();
  assert.equal(p.calls.length, 0);
  p.promote.value = false;
  await Promise.all([p.submit(), p.submit()]);
  assert.deepEqual(p.calls, [[12, [5, 4, 3, 2, 1], false, ""]]);
});

test("切换账号后不能沿用原试供表单", async () => {
  const p = page();
  await p.load();
  p.auth.token = "other";
  p.scores.value.fill(5);
  p.promote.value = true;
  await p.submit();
  assert.equal(p.calls.length, 0);
  assert.match(p.error.value, /重新打开/);
});

test("按北京时间验证时长，未满 24 小时不提交", async () => {
  const p = page("CANTEEN_ADMIN");
  await p.load();
  p.dates.value = [{ day: "2027-01-01", time: "10:30" }, { day: "2027-01-02", time: "10:29" }];
  await p.start();
  assert.equal(p.calls.length, 0);
  p.dates.value[1].time = "10:30";
  await p.start();
  assert.deepEqual(p.calls, [[7, "2027-01-01 10:30:00", "2027-01-02 10:30:00", ""]]);
});

test("试供日期按上海时区展示，结束时不再显示试供中", () => {
  const source = fs.readFileSync(require.resolve("../src/utils/catalog.ts"), "utf8");
  const out = {};
  new Function("exports", ts.transpile(source, { module: ts.ModuleKind.CommonJS }))(out);
  const dish = { supplyStatus: "TRIAL_LIMITED", limitedStartAt: "2027-01-01 00:00:00", limitedEndAt: "2027-01-02 00:00:00" };
  const start = Date.parse("2026-12-31T16:00:00Z");
  assert.equal(out.supplyLabel(dish, start - 1), "试供未开始");
  assert.equal(out.supplyLabel(dish, start), "试供中");
  assert.equal(out.supplyLabel(dish, start + 86400000), "试供已结束");
});
