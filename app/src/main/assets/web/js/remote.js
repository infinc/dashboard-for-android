/*
 * スマホ向けリモコン。プリセットの切り替え・タイマーの開始と停止・プライバシーモードの切り替え。
 * 3 秒ごとに状態を取り直す。操作の結果の状態は、各 API の応答でそのまま描き直す。
 * 対象の WebView が古くてもよいよう、var と function だけで書く。
 */
(function () {
  "use strict";
  var $ = function (id) { return document.getElementById(id); };
  var state = null;
  var shownAt = 0;

  function say(text, err) {
    $("msg").textContent = text || "";
    $("msg").className = "msg" + (err ? " err" : "");
  }

  function call(path, body) {
    return fetch(path, {
      method: body === undefined ? "GET" : "POST",
      headers: { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body)
    }).then(function (res) {
      if (res.status === 401) { location.reload(); throw new Error("unauthorized"); }
      return res.json().then(function (data) {
        if (!res.ok) throw new Error(data.detail || data.error || ("HTTP " + res.status));
        return data;
      });
    });
  }

  function mmss(sec) {
    var m = Math.floor(sec / 60), s = sec % 60;
    return m + ":" + (s < 10 ? "0" : "") + s;
  }

  function render() {
    if (!state) return;
    var root = $("presets");
    root.innerHTML = "";
    state.presets.forEach(function (p) {
      var b = document.createElement("button");
      b.type = "button";
      b.textContent = p.name;
      b.className = p.id === state.active ? "on" : "";
      b.addEventListener("click", function () {
        say("");
        call("/api/remote/preset", { id: p.id }).then(apply).catch(fail);
      });
      root.appendChild(b);
    });
    renderTimer();
    $("privacy").textContent = state.privacy ? L("オン（押すと表示に戻す）", "On (tap to show again)") : L("オフ（押すと内容を伏せる）", "Off (tap to hide contents)");
    $("privacy").className = "wide" + (state.privacy ? " on" : "");
    if (!state.screenReady) say(L("タブレットの画面が動いていないため、タイマーは操作できません", "The tablet screen isn't running, so the timer can't be controlled"), true);
  }

  /** 残り時間は毎秒、数字だけ描き直す（ボタンは描き直さない。押している最中に消えないように） */
  function renderTimer() {
    if (!state) return;
    var t = state.timer;
    var left = t.mode === "running" ? Math.max(0, t.remainingSec - Math.round((Date.now() - shownAt) / 1000)) : 0;
    $("timerView").textContent = t.mode === "running" ? mmss(left) : t.mode === "ringing" ? L("時間です", "Time's up") : "—";
    $("timerView").className = "timer" + (t.mode === "ringing" ? " ringing" : "");
    $("timerStop").style.display = t.mode === "idle" ? "none" : "";
  }

  function apply(s) { state = s; shownAt = Date.now(); render(); }
  function fail(e) { if (e.message !== "unauthorized") say(L("できませんでした: ", "Failed: ") + e.message, true); }

  var mins = document.querySelectorAll("button[data-min]");
  for (var i = 0; i < mins.length; i++) {
    mins[i].addEventListener("click", function () {
      say("");
      call("/api/remote/timer", { action: "start", minutes: Number(this.getAttribute("data-min")) }).then(apply).catch(fail);
    });
  }
  $("timerStop").addEventListener("click", function () {
    say("");
    call("/api/remote/timer", { action: "stop" }).then(apply).catch(fail);
  });
  $("privacy").addEventListener("click", function () {
    say("");
    call("/api/remote/privacy", { on: !(state && state.privacy) }).then(apply).catch(fail);
  });

  function poll() { call("/api/remote/state").then(apply).catch(fail); }
  poll();
  setInterval(poll, 3000);
  setInterval(renderTimer, 1000);
})();
