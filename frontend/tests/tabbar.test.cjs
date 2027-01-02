const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const ts = require("typescript");
const vue = require("vue");

const root = path.resolve(__dirname, "..");
const src = path.join(root, "src");
const config = JSON.parse(fs.readFileSync(path.join(src, "pages.json"), "utf8"));

test("tabBar pages are unique main-package entries with valid icons", () => {
  const mainPages = config.pages.map((page) => page.path);
  const subRoots = (config.subPackages || []).map((pkg) => pkg.root);
  assert.equal(new Set(mainPages).size, mainPages.length, "duplicate main-package page");
  for (const page of mainPages) {
    for (const subRoot of subRoots) {
      assert.equal(page.startsWith(`${subRoot}/`), false, `${page} overlaps subPackage ${subRoot}`);
    }
    assert.ok(fs.existsSync(path.join(src, `${page}.vue`)), `missing page file: ${page}`);
  }

  assert.ok(config.tabBar && Array.isArray(config.tabBar.list), "tabBar.list missing");
  assert.ok(config.tabBar.list.length > 0, "tabBar.list empty");
  const tabPaths = config.tabBar.list.map((item) => item.pagePath);
  assert.equal(new Set(tabPaths).size, tabPaths.length, "duplicate tabBar pagePath");
  for (const item of config.tabBar.list) {
    assert.ok(mainPages.includes(item.pagePath), `tabBar page not in main package: ${item.pagePath}`);
    assert.ok(item.text && item.text.trim(), `missing tabBar text: ${item.pagePath}`);
    for (const field of ["iconPath", "selectedIconPath"]) {
      const icon = path.join(src, item[field]);
      assert.ok(fs.existsSync(icon), `missing icon: ${item[field]}`);
      assert.ok(fs.statSync(icon).size <= 40 * 1024, `icon too large: ${item[field]}`);
    }
  }
});

test("navigateTo calls never target tabBar pages", () => {
  const tabPaths = new Set(config.tabBar.list.map((item) => `/${item.pagePath}`));
  const files = [];
  function walk(dir) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        walk(full);
      } else if (entry.name.endsWith(".vue")) {
        files.push(full);
      }
    }
  }
  walk(path.join(src, "pages"));

  for (const file of files) {
    const source = fs.readFileSync(file, "utf8");
    const calls = source.matchAll(/navigateTo\(\{\s*url:\s*[`"'`/]([^`'"?]+)/g);
    for (const call of calls) {
      const target = `/${call[1].replace(/^\/+/, "")}`;
      assert.equal(tabPaths.has(target), false, `${path.relative(src, file)} must use switchTab for ${target}`);
    }
  }
});

// Run a page's original <script setup> with stubbed uni/network boundaries.
function runSetup(relativePath, expose, mocks) {
  const source = fs.readFileSync(path.join(src, relativePath), "utf8");
  const script = source.split('<script setup lang="ts">')[1].split("</script>")[0];
  const js = ts.transpile(`${script}\nexport { ${expose} };`, {
    target: ts.ScriptTarget.ES2020,
    module: ts.ModuleKind.CommonJS,
  });
  const exports = {};
  const deps = { vue, ...mocks };
  new Function("require", "exports", "uni", js)((key) => deps[key], exports, mocks.uni);
  return exports;
}

const flush = () => new Promise((resolve) => setImmediate(resolve));

test("mine tab shows my feedback entry only to students", () => {
  const source = fs.readFileSync(path.join(src, "pages/tab/mine.vue"), "utf8");
  const template = source.slice(source.indexOf("<template>"), source.lastIndexOf("</template>"));
  const buttons = [...template.matchAll(/<button\b([^>]*)>([\s\S]*?)<\/button>/g)];
  const feedback = buttons.find((button) => button[2].includes("我的反馈"));
  const notifications = buttons.find((button) => button[2].includes("站内通知"));
  assert.ok(feedback, "missing my feedback button");
  assert.ok(notifications, "missing notifications button");
  assert.match(feedback[1], /v-if="showMyFeedback"/);
  assert.doesNotMatch(notifications[1], /v-if="showMyFeedback"/);

  for (const role of ["STUDENT", "STALL_STAFF", "CANTEEN_ADMIN", "SCHOOL_ADMIN", "OPERATOR"]) {
    for (const loggedIn of [true, false]) {
      const store = vue.reactive({
        token: loggedIn ? "token" : "",
        get isLoggedIn() { return Boolean(this.token); },
        role: loggedIn ? role : null,
        refreshMe: () => Promise.resolve(),
        clearSession() {},
      });
      const mocks = {
        "@/stores/auth": { useAuthStore: () => store },
        "@dcloudio/uni-app": { onShow() {} },
        uni: {},
      };
      const { showMyFeedback } = runSetup("pages/tab/mine.vue", "showMyFeedback", mocks);
      assert.equal(showMyFeedback.value, loggedIn && role === "STUDENT", `${role} loggedIn=${loggedIn}`);
    }
  }
});

test("canteens tab ignores stale request results and failures", async () => {
  const pending = [];
  const mocks = {
    "@/api/shop": {
      listCanteens: () => {
        const deferred = Promise.withResolvers();
        pending.push(deferred);
        return deferred.promise;
      },
    },
    "@dcloudio/uni-app": { onShow(fn) { mocks.show = fn; } },
    uni: { navigateTo() {} },
  };
  const page = runSetup("pages/tab/canteens.vue", "canteens, loading, error, load", mocks);

  mocks.show(); // seq 1
  mocks.show(); // seq 2
  assert.equal(pending.length, 2);

  const fresh = [{ id: 2, name: "latest" }];
  pending[1].resolve(fresh);
  await flush();
  assert.deepEqual(page.canteens.value, fresh);

  // A stale request resolving or failing later must not overwrite the latest list.
  pending[0].reject(new Error("stale failure"));
  await flush();
  assert.deepEqual(page.canteens.value, fresh);
  assert.equal(page.error.value, "");
  assert.equal(page.loading.value, false);

  // A latest failure also keeps an already displayed list instead of replacing it.
  mocks.show(); // seq 3
  pending[2].reject(new Error("latest failure"));
  await flush();
  assert.deepEqual(page.canteens.value, fresh);
  assert.equal(page.error.value, "");
  assert.equal(page.loading.value, false);

  // Initial failure with an empty list still surfaces an error state.
  const emptyPending = [];
  const emptyMocks = {
    "@/api/shop": {
      listCanteens: () => {
        const deferred = Promise.withResolvers();
        emptyPending.push(deferred);
        return deferred.promise;
      },
    },
    "@dcloudio/uni-app": { onShow(fn) { emptyMocks.show = fn; } },
    uni: { navigateTo() {} },
  };
  const emptyPage = runSetup("pages/tab/canteens.vue", "canteens, loading, error", emptyMocks);
  emptyMocks.show();
  emptyPending[0].reject(new Error("offline"));
  await flush();
  assert.equal(emptyPage.error.value, "offline");
  assert.equal(emptyPage.loading.value, false);
});
