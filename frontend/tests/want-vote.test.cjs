const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const ts = require("typescript");
const vue = require("vue");

class ApiError extends Error {
  constructor(code) {
    super(String(code));
    this.code = code;
  }
}

function mount() {
  const file = require.resolve("../src/components/FvWantVote.vue");
  const script = fs.readFileSync(file, "utf8").split('<script setup lang="ts">')[1].split("</script>")[0];
  const code = ts.transpile(script + "\nexport { state, busy, toggle, failed, refresh };", {
    module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020,
  });
  const props = vue.reactive({ archiveId: 21 });
  const auth = vue.reactive({ token: "a", role: "STUDENT", isLoggedIn: true });
  const calls = [];
  function wantVote(id, method) {
    const pending = Promise.withResolvers();
    calls.push({ id, method, ...pending });
    return pending.promise;
  }
  const deps = { vue, "@/api/wantVote": { wantVote }, "@/stores/auth": { useAuthStore: () => auth },
    "@/request": { ApiError } };
  const vm = {};
  new Function("require", "exports", "defineProps", "uni", code)(
    key => deps[key], vm, () => props, { showToast() {} },
  );
  return { ...vm, props, auth, calls };
}

const flush = () => new Promise(resolve => setImmediate(resolve));

test("使用档案 ID，连点只提交一次，投撤后采用服务端票数", async () => {
  const v = mount();
  v.calls[0].resolve({ voted: false, wantVoteCount: 1 });
  await flush();
  const vote = v.toggle();
  v.toggle();
  assert.equal(v.calls.length, 2);
  v.calls[1].resolve({ voted: true, wantVoteCount: 4 });
  await vote;
  assert.equal(v.state.value.wantVoteCount, 4);
  const withdraw = v.toggle();
  v.calls[2].resolve({ voted: false, wantVoteCount: 3 });
  await withdraw;
  assert.deepEqual(v.calls.map(c => [c.id, c.method]), [[21, "GET"], [21, "PUT"], [21, "DELETE"]]);
  assert.equal(v.state.value.voted, false);
});

test("切换档案和账号时忽略旧响应，访客和内部账号不能投票", async () => {
  const v = mount();
  v.props.archiveId = 22;
  v.auth.token = "b";
  v.calls[2].resolve({ voted: false, wantVoteCount: 5 });
  v.calls[1].resolve({ voted: true, wantVoteCount: 6 });
  v.calls[0].resolve({ voted: true, wantVoteCount: 7 });
  await flush();
  assert.equal(v.calls[2].id, 22);
  assert.deepEqual(v.state.value, { voted: false, wantVoteCount: 5 });
  v.auth.role = "OPERATOR";
  v.toggle();
  v.auth.isLoggedIn = false;
  v.auth.role = "VISITOR";
  v.toggle();
  assert.equal(v.calls.length, 3);
});

test("其他端已投票或撤票时重新查询，避免重复计数", async () => {
  for (const voted of [true, false]) {
    const v = mount();
    v.calls[0].resolve({ voted, wantVoteCount: 1 });
    await flush();
    const action = v.toggle();
    v.calls[1].reject(new ApiError(voted ? 404 : 4001));
    await flush();
    assert.equal(v.calls[2].method, "GET");
    v.calls[2].resolve({ voted: !voted, wantVoteCount: 2 });
    await action;
    assert.equal(v.state.value.voted, !voted);
    assert.equal(v.busy.value, false);
  }
});

test("网络异常后只重查状态，不自动重复写入", async () => {
  const v = mount();
  v.calls[0].resolve({ voted: false, wantVoteCount: 0 });
  await flush();
  const action = v.toggle();
  v.calls[1].reject(new ApiError(-1));
  await action;
  assert.equal(v.failed.value, true);
  const retry = v.refresh();
  v.calls[2].resolve({ voted: true, wantVoteCount: 1 });
  await retry;
  assert.deepEqual(v.calls.map(c => c.method), ["GET", "PUT", "GET"]);
  assert.equal(v.state.value.voted, true);
});
