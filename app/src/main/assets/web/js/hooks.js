/*
 * Web の設定画面の「Webhook」（「外からの通知」の面の下）。アプリの SettingsScreen.kt の HooksSection と同じ中身。
 *
 * 名前つきの受け口（POST /api/hook/{name}）を最大 8 個。口ごとにトークンがあり、通知・自作カードの値・プリセットの切り替え・
 * プライバシーモードのどれかを動かす。「全て保存」は通さず、変えるたびに /api/hooks/config へその場で保存する。
 * 文は L() で書くので、i18n-en.js の対訳は要らない。
 */
(function () {
  "use strict";

  var ACTIONS = [
    ["notify", function () { return L("通知を出す", "Show a notice"); }],
    ["widget", function () { return L("自作カードに値を送る", "Send a value to a custom card"); }],
    ["preset", function () { return L("プリセットを切り替える（操作）", "Switch preset (control)"); }],
    ["privacy", function () { return L("プライバシーモードを切り替える（操作）", "Toggle privacy mode (control)"); }]
  ];
  var MAX = 8;
  var info = null;
  var presets = [];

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
    var s = $("hooksStatus");
    if (!s) return;
    s.className = "status" + (kind ? " " + kind : "");
    s.textContent = text || "";
  }

  function items() {
    return (info ? info.items : []).map(function (h) {
      return { name: h.name, action: h.action, target: h.target, template: h.template, title: h.title };
    });
  }

  function save(patch, ok) {
    return api("/api/hooks/config", { method: "POST", body: JSON.stringify(patch) })
      .then(function (r) { info = r; render(); if (ok) status(ok, "ok"); })
      .catch(function (e) { status(L("エラー: ", "Error: ") + e.message, "err"); render(); });
  }

  function change(index, fields, regenerate) {
    var list = items();
    Object.assign(list[index], fields);
    if (regenerate) list[index].regenerate = true;
    return save({ items: list }, L("保存しました", "Saved"));
  }

  function targetControl(h, index) {
    if (h.action === "widget") {
      var s = el("select");
      ["w1", "w2", "w3", "w4"].forEach(function (id, i) {
        var o = el("option", { value: id, text: L("自作 ", "Custom ") + (i + 1) });
        if (h.target === id) o.selected = true;
        s.appendChild(o);
      });
      s.addEventListener("change", function () { change(index, { target: s.value }); });
      return s;
    }
    if (h.action === "preset") {
      var p = el("select");
      p.appendChild(el("option", { value: "", text: L("本文の preset で決める", "Decided by the body's \"preset\"") }));
      presets.forEach(function (x) {
        var o = el("option", { value: x.id, text: x.name });
        if (h.target === x.id) o.selected = true;
        p.appendChild(o);
      });
      p.addEventListener("change", function () { change(index, { target: p.value }); });
      return p;
    }
    if (h.action === "privacy") {
      var q = el("select");
      [["toggle", L("切り替える", "Toggle")], ["on", L("入れる", "Turn on")], ["off", L("切る", "Turn off")]].forEach(function (x) {
        var o = el("option", { value: x[0], text: x[1] });
        if (h.target === x[0]) o.selected = true;
        q.appendChild(o);
      });
      q.addEventListener("change", function () { change(index, { target: q.value }); });
      return q;
    }
    return null;
  }

  function example(h) {
    var base = info.lanUrl || "http://" + L("<タブレットの IP>", "<tablet IP>") + ":8080/api/hook/";
    return "curl -X POST " + base + h.name + " \\\n" +
      "  -H 'Authorization: Bearer " + (h.token || "") + "' \\\n" +
      "  -H 'Content-Type: application/json' \\\n" +
      "  -d '{\"value1\":\"" + L("玄関", "Door") + "\",\"value2\":\"" + L("開きました", "opened") + "\"}'";
  }

  function row(h, index) {
    var box = el("div", { className: "field", style: "border:1px solid var(--border,#444);border-radius:10px;padding:12px" });
    var head = el("div", { className: "row" }, [el("code", { text: h.name })]);
    var del = el("button", { type: "button", className: "ghost", text: L("削除", "Delete") });
    del.addEventListener("click", function () {
      if (!confirm(L("この口を削除します。送る側の設定も直してください。", "Delete this hook? Update the sender too."))) return;
      var list = items();
      list.splice(index, 1);
      save({ items: list }, L("削除しました", "Deleted"));
    });
    var regen = el("button", { type: "button", className: "ghost", text: L("トークンを作り直す", "Regenerate the token") });
    regen.addEventListener("click", function () {
      if (!confirm(L("トークンを作り直します。送る側の設定も直す必要があります。", "Regenerate the token? Update the sender too."))) return;
      change(index, {}, true);
    });
    head.appendChild(regen);
    head.appendChild(del);
    box.appendChild(head);

    var action = el("select");
    ACTIONS.forEach(function (a) {
      var o = el("option", { value: a[0], text: a[1]() });
      if (h.action === a[0]) o.selected = true;
      action.appendChild(o);
    });
    action.addEventListener("change", function () { change(index, { action: action.value, target: "" }); });
    box.appendChild(el("div", { className: "row", style: "margin-top:8px" }, [action]));

    var tc = targetControl(h, index);
    if (tc) box.appendChild(el("div", { className: "row", style: "margin-top:8px" }, [tc]));

    if (h.action === "notify" || h.action === "widget") {
      var tpl = el("input", { type: "text", maxlength: "200", autocomplete: "off", placeholder: h.action === "notify" ? L("通知の文（例: {value1}: {value2}）", "Notice text (e.g. {value1}: {value2})") : L("送る値（例: {value1}。空なら本文そのまま）", "Value to send (e.g. {value1}; empty = the body as is)") });
      tpl.value = h.template || "";
      tpl.addEventListener("change", function () { change(index, { template: tpl.value }); });
      box.appendChild(el("div", { className: "row", style: "margin-top:8px" }, [tpl]));
    }
    if (h.action === "notify") {
      var title = el("input", { type: "text", maxlength: "40", autocomplete: "off", placeholder: L("見出し（空なら受けた title、なければ「お知らせ」）", "Title (empty = the received title, else \"Notice\")") });
      title.value = h.title || "";
      title.addEventListener("change", function () { change(index, { title: title.value }); });
      box.appendChild(el("div", { className: "row", style: "margin-top:8px" }, [title]));
    }
    var pre = el("pre", { text: example(h) });
    pre.style.cssText = "white-space:pre-wrap;font-size:12px;margin-top:10px";
    box.appendChild(pre);
    return box;
  }

  function render() {
    var root = $("hooksRoot");
    if (!root || !info) return;
    root.innerHTML = "";
    root.appendChild(el("h2", { text: L("Webhook（名前つきの受け口）", "Webhooks (named endpoints)"), style: "margin-top:32px" }));
    root.appendChild(el("p", { className: "lead", text: L(
      "口ごとにトークンがあり、通知・自作カードの値・プリセットの切り替え・プライバシーモードを動かせます。Home Assistant の rest_command・iPhone のショートカット・cron などから、IFTTT 形式の JSON（value1・value2・value3）もそのまま送れます。受けるだけで、こちらから外へは送りません。LAN 公開と PIN が要ります。",
      "Each hook has its own token and can show a notice, send a value to a custom card, switch presets or toggle privacy mode. Works with Home Assistant rest_command, iPhone Shortcuts, cron and IFTTT-style JSON (value1, value2, value3). Receive-only; nothing is sent out. Needs LAN access and a PIN."
    ) }));

    var allow = el("input", { type: "checkbox" });
    allow.checked = !!info.allowControl;
    allow.addEventListener("change", function () {
      if (allow.checked && !confirm(L("プリセットやプライバシーモードを外から動かせる口を許します。トークンを知っている人が画面の見え方を変えられます。続けますか？", "Allow hooks that switch presets or privacy mode? Anyone with the token can change what the screen shows."))) { allow.checked = false; return; }
      save({ allowControl: allow.checked }, L("保存しました", "Saved"));
    });
    var lab = el("label", { className: "check" }, [allow, el("span", { text: " " + L("操作もできる口（プリセット・プライバシーモード）を許す", " Allow control hooks (presets, privacy mode)") })]);
    root.appendChild(el("div", { className: "field" }, [lab]));

    info.items.forEach(function (h, i) { root.appendChild(row(h, i)); });

    if (info.items.length < MAX) {
      var name = el("input", { type: "text", maxlength: "32", autocomplete: "off", placeholder: L("口の名前（英小文字・数字・ハイフン。例: door）", "Hook name (a-z, 0-9, hyphen; e.g. door)") });
      var add = el("button", { type: "button", className: "ghost", text: L("口を追加", "Add a hook") });
      add.addEventListener("click", function () {
        var n = name.value.trim().toLowerCase();
        if (!/^[a-z0-9][a-z0-9-]{0,31}$/.test(n)) { status(L("名前は英小文字・数字・ハイフンで、32 文字までです", "Use a-z, 0-9 and hyphens, up to 32 characters"), "err"); return; }
        if (info.items.some(function (h) { return h.name === n; })) { status(L("同じ名前があります", "That name is taken"), "err"); return; }
        var list = items();
        list.push({ name: n, action: "notify", target: "", template: "", title: "" });
        save({ items: list }, L("追加しました", "Added"));
      });
      root.appendChild(el("div", { className: "row" }, [name, add]));
    }
    if (!info.lanEnabled) root.appendChild(el("div", { className: "notice", text: L("他の端末から送るには「ネットワーク」で LAN 公開を有効にしてください。", "To send from other devices, enable LAN access under \"Network\".") }));
    root.appendChild(el("div", { className: "hint", text: L(
      "ヘッダーを付けられない相手のために、トークンは URL の ?token=… でも受けます（URL にトークンが残るので、できれば Authorization ヘッダーで）。本文は 8 KB まで。口ごとに 1 秒に 1 回まで。トークンを 10 回まちがえた端末は 10 分受け付けません。",
      "For senders that can't set headers, the token is also accepted as ?token=… (it stays in the URL, so prefer the Authorization header). Body up to 8 KB. Once a second per hook. A device that sends a wrong token 10 times is refused for 10 minutes."
    ) }));
    root.appendChild(el("div", { className: "status", id: "hooksStatus" }));
  }

  function load() {
    Promise.all([
      api("/api/hooks/config"),
      api("/api/remote/state").catch(function () { return { presets: [] }; })
    ]).then(function (r) { info = r[0]; presets = r[1].presets || []; render(); })
      .catch(function () { /* ログイン前など。面が開かれたら読み直す */ });
  }

  window.DashHooks = { load: load };
  document.addEventListener("DOMContentLoaded", load);
  if (document.readyState !== "loading") load();
})();
