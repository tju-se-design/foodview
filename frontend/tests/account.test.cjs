const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const ts = require("typescript");
const vue = require("vue");

// 运行页面原始 setup，替换小程序运行时和网络边界，保留 Vue 的异步 watch 调度。
function page(name, expose, mocks) {
  const file = require.resolve("../src/pages/account/" + name + ".vue");
  const script = fs.readFileSync(file, "utf8").split('<script setup lang="ts">')[1].split("</script>")[0];
  const source = script.replaceAll("import.meta.env.DEV", "false") + "\nexport { " + expose + " };";
  const js = ts.transpile(source, { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS });
  const exports = {};
  const deps = { vue, ...mocks };
  new Function("require", "exports", "uni", "getCurrentPages", js)(
    (key) => deps[key], exports, mocks.uni, () => mocks.pages ?? [],
  );
  return exports;
}

function fixture() {
  const store = vue.reactive({
    token: "",
    get isLoggedIn() { return Boolean(this.token); },
    clearSession() { this.token = ""; },
    setSession(result) { this.token = result.token; },
  });
  const mock = {
    store,
    "@/stores/auth": { useAuthStore: () => store },
    "@dcloudio/uni-app": {
      onShow(fn) { mock.show = fn; },
      onUnload(fn) { mock.leave = fn; },
      onHide(fn) { mock.hide = fn; },
    },
    uni: {
      login(opts) { mock.wechat = opts; },
      showToast() {},
      navigateBack() {},
      reLaunch() {},
      showModal(opts) { mock.modal = opts; },
    },
  };
  return mock;
}

function loginPage() {
  const mocks = fixture();
  const pending = Promise.withResolvers();
  mocks["@/api/auth"] = { internalLogin: () => pending.promise };
  const login = page("login", "username,password,errorText,handleInternalLogin,handleWechatLogin,continueAsVisitor", mocks);
  login.username.value = "test-user";
  login.password.value = "test-only";
  return { mocks, login, pending };
}

for (const action of ["visitor", "unload"]) {
  test("ignore late login after " + action, async () => {
    const { mocks, login, pending } = loginPage();
    const request = login.handleInternalLogin();
    if (action === "visitor") login.continueAsVisitor();
    else mocks.leave();
    pending.resolve({ token: "old" });
    await request;
    assert.equal(mocks.store.token, "");
  });
}

test("late WeChat failure cannot clear a successful internal login", async () => {
  const { mocks, login, pending } = loginPage();
  login.handleWechatLogin();
  const request = login.handleInternalLogin();
  pending.resolve({ token: "new" });
  await request;
  mocks.wechat.fail();
  assert.equal(mocks.store.token, "new");
});

test("WeChat refusal leaves the visitor signed out", () => {
  const { mocks, login } = loginPage();
  login.handleWechatLogin();
  mocks.wechat.fail();
  assert.equal(mocks.store.token, "");
});

for (const method of ["internal", "wechat"]) {
  test("late " + method + " callback cannot change another page's session", async () => {
    const { mocks, login, pending } = loginPage();
    const first = method === "internal" ? login.handleInternalLogin() : login.handleWechatLogin();
    mocks.hide();

    mocks["@/api/auth"] = { internalLogin: async () => ({ token: "second" }) };
    const second = page("login", "username,password,handleInternalLogin", mocks);
    second.username.value = "second-user";
    second.password.value = "test-only";
    await second.handleInternalLogin();
    assert.equal(mocks.store.token, "second");

    if (method === "internal") {
      pending.resolve({ token: "first" });
      await first;
    } else {
      mocks.wechat.fail();
    }
    assert.equal(mocks.store.token, "second");
  });
}

function loginNavigation() {
  const { mocks, login, pending } = loginPage();
  const home = { route: "pages/index/index" };
  const form = { route: "pages/account/login" };
  const stack = [home, form];
  const launches = [];
  let back;
  mocks.pages = stack;
  mocks.uni.navigateBack = (options) => { back = options; };
  mocks.uni.reLaunch = ({ url }) => launches.push(url);
  async function submit() {
    const request = login.handleInternalLogin();
    pending.resolve({ token: "current" });
    await request;
  }
  return { mocks, login, stack, launches, submit, back: () => back };
}

test("direct login opens home without trying to pop a one-page stack", async () => {
  const nav = loginNavigation();
  nav.stack.shift();
  await nav.submit();
  assert.equal(nav.back(), undefined);
  assert.deepEqual(nav.launches, ["/pages/index/index"]);
});

test("a successful return to notifications must not send the user home", async (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const nav = loginNavigation();
  nav.stack[0].route = "pages/account/notifications";
  await nav.submit();
  assert.equal(nav.back().delta, 1);
  nav.stack.pop();
  t.mock.timers.tick(5000);
  assert.deepEqual(nav.launches, []);
});

test("a stuck login page falls back once even if the back call reports success", async (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const nav = loginNavigation();
  await nav.submit();
  nav.back().success?.({ errMsg: "navigateBack:ok" });
  assert.deepEqual(nav.launches, []);
  t.mock.timers.tick(5000);
  assert.deepEqual(nav.launches, ["/pages/index/index"]);
  nav.back().fail();
  assert.equal(nav.launches.length, 1);
});

test("explicit back failure immediately returns home only once", async (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const nav = loginNavigation();
  await nav.submit();
  nav.back().fail();
  assert.deepEqual(nav.launches, ["/pages/index/index"]);
  t.mock.timers.tick(5000);
  assert.equal(nav.launches.length, 1);
});

for (const direct of [true, false]) {
  test("failed home navigation keeps the session and explains recovery, direct=" + direct, async () => {
    const nav = loginNavigation();
    if (direct) nav.stack.shift();
    nav.mocks.uni.reLaunch = ({ fail }) => fail();
    await nav.submit();
    if (!direct) nav.back().fail();
    assert.equal(nav.mocks.store.token, "current");
    assert.equal(nav.login.password.value, "");
    assert.match(nav.login.errorText.value, direct ? /重新进入应用/ : /手动返回/);
  });
}

test("a late home navigation failure cannot overwrite a new login", async () => {
  const nav = loginNavigation();
  let failure;
  nav.mocks.uni.reLaunch = ({ fail }) => { failure = fail; };
  await nav.submit();
  nav.back().fail();
  nav.login.handleWechatLogin();
  failure();
  assert.equal(nav.login.errorText.value, "");
});

for (const action of ["unload", "hide", "visitor", "switch", "another login"]) {
  test("ignore delayed back failure and timer after " + action, async (t) => {
    t.mock.timers.enable({ apis: ["setTimeout"] });
    const nav = loginNavigation();
    await nav.submit();
    const back = nav.back();
    if (action === "unload") nav.mocks.leave();
    if (action === "hide") nav.mocks.hide();
    if (action === "visitor") nav.login.continueAsVisitor();
    if (action === "switch") nav.mocks.store.token = "other";
    if (action === "another login") nav.login.handleWechatLogin();
    back.fail();
    t.mock.timers.tick(5000);
    assert.equal(nav.launches.length, action === "visitor" ? 1 : 0);
  });
}

function notifications() {
  const mocks = fixture();
  const requests = [];
  mocks["@/api/notification"] = {
    getNotifications() {
      const request = Promise.withResolvers();
      requests.push(request);
      return request.promise;
    },
    markNotificationRead: async () => {},
  };
  const view = page("notifications", "records,unreadCount,handleRead,loadMore", mocks);
  mocks.store.token = "A";
  mocks.show();
  return { view, mocks, requests };
}

const tick = () => new Promise((resolve) => setImmediate(resolve));
test("same-tick account switch, stale refresh and late reads stay isolated", async () => {
  const { view, mocks, requests } = notifications();
  const row = { records: [{ id: 4, isRead: false }], page: 1, total: 1, unreadCount: 1 };
  requests.shift().resolve(row);
  await tick();
  assert.equal(view.records.value.length, 1);
  mocks.show();
  const stale = requests.shift();
  const read = view.handleRead(view.records.value[0]);
  await tick();
  requests.shift().resolve({ ...row, records: [{ id: 4, isRead: true }], unreadCount: 0 });
  await read;
  stale.resolve({ ...row, records: [{ id: 4, isRead: false }] });
  await tick();
  assert.equal(view.records.value[0].isRead, true);
  assert.equal(view.unreadCount.value, 0);
  mocks.store.token = "B";
  mocks.show();
  requests.shift().resolve({ ...row, records: [{ id: 5, isRead: false }] });
  await tick();
  assert.deepEqual(view.records.value.map((item) => item.id), [5]);
  const pending = view.handleRead(view.records.value[0]);
  await tick();
  mocks.store.token = "C";
  requests.shift().resolve({ unreadCount: 8 });
  await pending;
  assert.equal(view.unreadCount.value, 0);
  assert.equal(view.records.value.length, 0);
});

test("another device already marked an item read before page two", async () => {
  const { view, requests } = notifications();
  const records = Array.from({ length: 20 }, (_, i) => ({ id: i, isRead: false }));
  requests.shift().resolve({ records, page: 1, total: 21, unreadCount: 21 });
  await tick();
  const more = view.loadMore();
  requests.shift().resolve({ records: [{ id: 20, isRead: false }], page: 2, total: 21, unreadCount: 20 });
  await more;
  const read = view.handleRead(view.records.value[0]);
  await tick();
  requests.shift().resolve({ unreadCount: 20 });
  await read;
  assert.equal(view.unreadCount.value, 20);
  assert.equal(view.records.value.length, 21);
});

test("generated credential is displayed once and excluded from account state", async () => {
  const mocks = fixture();
  mocks.store.token = "operator";
  mocks["@/api/adminAccount"] = {
    createInternalAccount: async () => ({ id: 3, username: "demo", initialPassword: "one-time" }),
  };
  const view = page("admin-accounts", "roleIndex,handleCreate,lastCreated", mocks);
  view.roleIndex.value = 2;
  await view.handleCreate();
  assert.match(mocks.modal.content, /one-time/);
  assert.equal("initialPassword" in view.lastCreated.value, false);
});

test("late status update after operator switch does not leak state or toast", async () => {
  const mocks = fixture();
  const toasts = [];
  mocks.uni.showToast = (opts) => toasts.push(opts);
  const pendingToggle = Promise.withResolvers();
  const pendingManage = Promise.withResolvers();
  let call = 0;
  mocks.store.token = "operator-A";
  mocks["@/api/adminAccount"] = {
    createInternalAccount: async () => ({ id: 7, username: "staff7", status: "ACTIVE", initialPassword: "secret" }),
    updateAccountStatus: () => (++call === 1 ? pendingToggle.promise : pendingManage.promise),
  };
  const view = page("admin-accounts", "roleIndex,manageAccountIdText,handleCreate,toggleStatus,handleManageStatus,lastCreated", mocks);
  view.roleIndex.value = 2;
  await view.handleCreate();
  assert.equal(view.lastCreated.value.id, 7);

  // Switch operator while toggleStatus is in-flight -> lastCreated clears and late response is ignored
  const toggleReq = view.toggleStatus();
  mocks.store.token = "operator-B";
  await tick();
  assert.equal(view.lastCreated.value, null);
  pendingToggle.resolve({ id: 7, username: "staff7", status: "DISABLED" });
  await toggleReq;
  assert.equal(view.lastCreated.value, null);
  assert.equal(toasts.length, 0);

  // Switch operator while handleManageStatus is in-flight -> late rejection produces no stale toast
  view.manageAccountIdText.value = "7";
  const manageReq = view.handleManageStatus("ACTIVE");
  mocks.store.token = "";
  pendingManage.reject(new Error("old session failed"));
  await manageReq;
  assert.equal(toasts.length, 0);
});

function adminFixture() {
  const mock = fixture();
  mock.store.token = "operator";
  const create = Promise.withResolvers();
  const update = Promise.withResolvers();
  const modals = [];
  const toasts = [];
  mock.uni.showModal = (opts) => modals.push(opts);
  mock.uni.showToast = (opts) => toasts.push(opts.title);
  mock["@/api/adminAccount"] = {
    createInternalAccount: () => create.promise,
    updateAccountStatus: () => update.promise,
  };
  const view = page("admin-accounts", "roleIndex,handleCreate,lastCreated,toggleStatus", mock);
  view.roleIndex.value = 2;
  return { mock, view, create, update, modals, toasts };
}

for (const action of ["resume", "unload", "switch"]) {
  test("hidden account creation response on " + action, async () => {
    const { mock, view, create, modals } = adminFixture();
    const request = view.handleCreate();
    mock.hide();
    create.resolve({ id: 3, username: "demo", initialPassword: "temporary" });
    await request;
    assert.equal(modals.length, 0);
    if (action === "unload") mock.leave();
    if (action === "switch") mock.store.token = "another";
    mock.show();
    mock.show();
    assert.equal(modals.length, action === "resume" ? 1 : 0);
    if (action === "resume") {
      assert.match(modals[0].content, /temporary/);
      assert.equal("initialPassword" in view.lastCreated.value, false);
    }
  });
}

test("an incomplete result never displays an undefined password", async () => {
  const { view, create, modals } = adminFixture();
  const request = view.handleCreate();
  create.resolve({ id: 8, username: "incomplete" });
  await request;
  assert.equal(view.lastCreated.value.id, 8);
  assert.match(modals[0].content, /请勿重复创建/);
  assert.doesNotMatch(modals[0].content, /undefined/);
});

test("network failure warns against duplicate creation", async () => {
  const { view, create, modals } = adminFixture();
  const request = view.handleCreate();
  create.reject(new Error("timeout"));
  await request;
  assert.match(modals[0].content, /请勿重复创建/);
});

test("old toggle cannot replace the latest account card", async () => {
  const { view, create, update, toasts } = adminFixture();
  view.lastCreated.value = { id: 1, status: "ACTIVE" };
  const toggle = view.toggleStatus();
  const request = view.handleCreate();
  create.resolve({ id: 2, username: "next", initialPassword: "temporary" });
  await request;
  update.resolve({ id: 1, status: "DISABLED" });
  await toggle;
  assert.equal(view.lastCreated.value.id, 2);
  assert.match(toasts[0], /#1/);
});

function passwordFixture() {
  const mock = fixture();
  mock.store.token = "A";
  const change = Promise.withResolvers();
  const refresh = Promise.withResolvers();
  const messages = [];
  let calls = 0;
  mock.store.refreshMe = () => refresh.promise;
  mock.uni.showToast = (opts) => messages.push(opts.title);
  mock["@/api/auth"] = { changePassword() { calls++; return change.promise; } };
  const view = page("../index/index", "handleChangePassword,oldPassword,newPassword,showPwdPanel,changingPwd", mock);
  view.oldPassword.value = "placeholder";
  view.newPassword.value = "餐".repeat(24);
  return { mock, change, refresh, view, messages, calls: () => calls };
}

for (const result of ["success", "error"]) {
  test("session expiry clears password fields and ignores late " + result, async () => {
    const { mock, change, view, messages } = passwordFixture();
    const request = view.handleChangePassword();
    mock.store.clearSession();
    assert.equal(view.oldPassword.value, "");
    assert.equal(view.newPassword.value, "");
    mock.store.token = "B";
    view.oldPassword.value = "new session";
    view.newPassword.value = "new input";
    view.showPwdPanel.value = true;
    if (result === "success") change.resolve();
    else change.reject(new Error("late"));
    await request;
    assert.equal(view.oldPassword.value, "new session");
    assert.equal(view.newPassword.value, "new input");
    assert.equal(view.showPwdPanel.value, true);
    assert.deepEqual(messages, []);
  });
}

test("password byte limit, single submit and refresh failure", async () => {
  const { view, calls, change, refresh, messages } = passwordFixture();
  view.newPassword.value += "a";
  await view.handleChangePassword();
  assert.equal(calls(), 0);
  view.newPassword.value = "🍚".repeat(18);
  const request = view.handleChangePassword();
  await view.handleChangePassword();
  assert.equal(calls(), 1);
  change.resolve();
  await tick();
  refresh.reject(new Error("offline"));
  await request;
  assert.match(messages.at(-1), /密码已更新，资料刷新失败/);
  assert.equal(view.changingPwd.value, false);
});

test("switch during profile refresh ignores stale completion", async () => {
  const { mock, view, change, refresh, messages } = passwordFixture();
  const request = view.handleChangePassword();
  change.resolve();
  await tick();
  mock.store.token = "B";
  refresh.resolve();
  await request;
  assert.deepEqual(messages, []);
});
