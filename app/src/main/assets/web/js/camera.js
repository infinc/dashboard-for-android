/*
 * Web の設定画面の「カメラ」の面。アプリの SettingsScreen.kt の CameraSection と同じ中身。
 * スナップショット（静止画）の URL を最大 4 台。変えるたびに /api/camera/config へその場で保存する（「全て保存」は通さない）。
 * パスワードは書き込み専用（読み出しは passwordSet だけ）。文は L() で書くので、i18n-en.js の対訳は要らない。
 */
(function () {
  "use strict";

  var MAX = 4;
  var INTERVALS = [2, 5, 10, 30];
  var info = null;

  function $(id) { return document.getElementById(id); }

  function api(path, options) {
    options = options || {};
    var init = { cache: "no-store", method: options.method || "GET" };
    if (options.body) { init.body = options.body; init.headers = { "Content-Type": "application/json" }; }
    return fetch(path, init).then(function (res) {
      return res.text().then(function (t) {
        var data = t ? JSON.parse(t) : null;
        if (!res.ok) throw new Error((data && (data.detail || data.error)) || "HTTP " + res.status);
        return data;
      });
    });
  }

  function el(tag, attrs, children) {
    var e = document.createElement(tag);
    for (var k in (attrs || {})) {
      if (k === "text") e.textContent = attrs[k];
      else if (k === "className") e.className = attrs[k];
      else e.setAttribute(k, attrs[k]);
    }
    (children || []).forEach(function (c) { e.appendChild(c); });
    return e;
  }

  function status(text, kind) {
    var s = $("cameraStatus");
    if (!s) return;
    s.className = "status" + (kind ? " " + kind : "");
    s.textContent = text || "";
  }

  function items() {
    return (info ? info.items : []).map(function (c) {
      return { id: c.id, name: c.name, url: c.url, user: c.user, intervalSec: c.intervalSec, motionAlert: c.motionAlert };
    });
  }

  function save(list, ok) {
    return api("/api/camera/config", { method: "POST", body: JSON.stringify({ items: list }) })
      .then(function (r) { info = r; render(); if (ok) status(ok, "ok"); })
      .catch(function (e) { status(L("エラー: ", "Error: ") + e.message, "err"); render(); });
  }

  function text(placeholder, value, type, onChange) {
    var i = el("input", { type: type || "text", autocomplete: "off", placeholder: placeholder, maxlength: "500" });
    i.value = value || "";
    i.addEventListener("change", function () { onChange(i.value); });
    return el("div", { className: "row", style: "margin-top:8px" }, [i]);
  }

  function row(c, index) {
    var box = el("div", { className: "field", style: "border:1px solid var(--border,#444);border-radius:10px;padding:12px" });
    var del = el("button", { type: "button", className: "ghost", text: L("削除", "Delete") });
    del.addEventListener("click", function () {
      if (!confirm(L("このカメラを削除します。", "Delete this camera?"))) return;
      var list = items();
      list.splice(index, 1);
      save(list, L("削除しました", "Deleted"));
    });
    box.appendChild(el("div", { className: "row" }, [el("code", { text: c.id.toUpperCase() }), del]));
    function change(fields, extra) {
      var list = items();
      Object.assign(list[index], fields, extra || {});
      save(list, L("保存しました", "Saved"));
    }
    box.appendChild(text(L("名前（例: 玄関）", "Name (e.g. Door)"), c.name, "text", function (v) { change({ name: v }); }));
    box.appendChild(text(L("スナップショットの URL（http://192.168.x.x/snapshot.jpg など）", "Snapshot URL (e.g. http://192.168.x.x/snapshot.jpg)"), c.url, "text", function (v) { change({ url: v }); }));
    box.appendChild(text(L("ユーザー名（Basic 認証。なければ空）", "User name (Basic auth; empty if none)"), c.user, "text", function (v) { change({ user: v }); }));
    box.appendChild(text(c.passwordSet ? L("パスワード（設定済み。変える場合のみ入力）", "Password (set; enter only to change)") : L("パスワード（なければ空）", "Password (empty if none)"), "", "password", function (v) { if (v) change({}, { password: v }); }));

    var interval = el("select");
    INTERVALS.forEach(function (s) {
      var o = el("option", { value: String(s), text: L(s + " 秒ごと", "every " + s + " s") });
      if (c.intervalSec === s) o.selected = true;
      interval.appendChild(o);
    });
    interval.addEventListener("change", function () { change({ intervalSec: parseInt(interval.value, 10) }); });
    box.appendChild(el("div", { className: "row", style: "margin-top:8px" }, [interval]));

    var motion = el("input", { type: "checkbox" });
    motion.checked = !!c.motionAlert;
    motion.addEventListener("change", function () { change({ motionAlert: motion.checked }); });
    box.appendChild(el("div", { className: "row", style: "margin-top:8px" }, [el("label", { className: "toggle" }, [motion, el("span", { text: " " + L("動きを見つけたら通知する（3 コマ続けて動いたとき。1 分に 1 回まで）", " Notify on motion (3 frames in a row; at most once a minute)") })])]));
    return box;
  }

  function render() {
    var root = $("cameraRoot");
    if (!root || !info) return;
    root.innerHTML = "";
    info.items.forEach(function (c, i) { root.appendChild(row(c, i)); });
    if (info.items.length < MAX) {
      var add = el("button", { type: "button", className: "ghost", text: L("カメラを追加", "Add a camera") });
      add.addEventListener("click", function () {
        var list = items();
        list.push({ id: "", name: "", url: "", user: "", intervalSec: 5, motionAlert: false });
        save(list, L("追加しました。URL を入れてください", "Added. Enter its URL"));
      });
      root.appendChild(el("div", { className: "row" }, [add]));
    }
    root.appendChild(el("div", { className: "status", id: "cameraStatus" }));
  }

  function load() {
    api("/api/camera/config").then(function (r) { info = r; render(); }).catch(function () { /* ログイン前など */ });
  }

  window.DashCamera = { load: load };
  document.addEventListener("DOMContentLoaded", load);
  if (document.readyState !== "loading") load();
})();
