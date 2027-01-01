const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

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
