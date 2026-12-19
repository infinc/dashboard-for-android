/*
 * PC・LAN の他端末から開く設定画面。USB(adb forward)経由の localhost からは認証なしで開ける。
 * LAN から開いた場合は先に PIN でログインしている必要がある。
 *
 * 各面の変更は画面上に溜めておき、左下の「全て保存」で 1 回にまとめて送る（POST /api/settings）。
 * 送る中身は collect() が画面上の全入力から組み立てる。読み込み直後の collect() と比べて、
 * 違えば「未保存の変更あり」とみなす。
 */
(function () {
  "use strict";

  var $ = function (id) { return document.getElementById(id); };
  var config = null;
  var device = null;
  var baseline = "";
  var pendingLocation = null;
  // 運行情報で選んでいる路線。一覧を読み込めていなくても、保存済みの選択を消さないよう入力とは別に持つ
  var trainSelected = [];
  var railwayChoices = [];
  var saving = false;
  // カードの配置。saved は保存する配置（空なら自動）、rows は画面に描く並び（自動のときも幅つき）、auto は自動へ戻せないときの理由
  // 横向き（L）と縦向き（P）で別々に持つ。いま編集している向きは layoutMode
  var LS = { L: { saved: [], rows: [], auto: null }, P: { saved: [], rows: [], auto: null } };
  var layoutMode = "L";
  // スマートホームのカードに出さない機器（service:id）。機器の一覧は /api/state の home.devices
  var homeHidden = [];

  function api(path, options) {
    options = options || {};
    var init = { cache: "no-store", method: options.method || "GET" };
    if (options.body) {
      init.body = options.body;
      init.headers = { "Content-Type": "application/json" };
    }
    return fetch(path, init).then(function (res) {
      return res.text().then(function (t) {
        var data = t ? JSON.parse(t) : null;
        if (!res.ok) throw new Error((data && (data.detail || data.error)) || "HTTP " + res.status);
        return data;
      });
    });
  }

  function setStatus(id, message, kind) {
    var el = $(id);
    if (!el) return;
    el.textContent = message;
    el.className = "status" + (kind ? " " + kind : "");
  }

  function copy(o) {
    var out = {};
    for (var k in (o || {})) out[k] = o[k];
    return out;
  }

  /** 後から足した通知（Models.kt の NotificationConfig の *Enabled / *Tone と同じ名前）。 */
  var NOTICE_KEYS = ["batteryLow", "batteryHot", "memo", "wifiLost", "rain"];

  function fillSelect(id, choices) {
    var el = $(id);
    el.innerHTML = "";
    for (var i = 0; i < choices.length; i++) {
      var opt = document.createElement("option");
      opt.value = choices[i].value;
      opt.textContent = choices[i].label;
      el.appendChild(opt);
    }
  }

  // ---------------------------------------------------------------- メニュー

  function showPane(name) {
    var items = document.querySelectorAll(".nav-item");
    var panes = document.querySelectorAll(".pane");
    var found = false;
    var i;
    for (i = 0; i < panes.length; i++) {
      var on = panes[i].getAttribute("data-pane") === name;
      if (on) found = true;
      panes[i].classList.toggle("active", on);
    }
    if (!found) return showPane("general");
    for (i = 0; i < items.length; i++) {
      items[i].classList.toggle("active", items[i].getAttribute("data-pane") === name);
    }
    $("panes").scrollTop = 0;
    if (location.hash !== "#" + name) location.hash = name;
    if (name === "status") loadStatus();
    if (name === "backup") loadLocalBackups();
    if (name === "notifyapi") loadNotify();
    if (name === "widgets") window.DashWidgets.onShow();
  }

  (function bindNav() {
    var items = document.querySelectorAll(".nav-item");
    for (var i = 0; i < items.length; i++) {
      items[i].addEventListener("click", function () { showPane(this.getAttribute("data-pane")); });
    }
    window.addEventListener("hashchange", function () { showPane(location.hash.replace("#", "") || "general"); });
  })();

  // ---------------------------------------------------------------- 保存する中身

  /** 画面上のすべての入力から、保存する中身を組み立てる。 */
  function collect() {
    var display = copy(config.display);
    display.accent = $("accent").value;
    display.theme = $("theme").value;
    display.cardOpacity = Number($("cardOpacity").value) / 100;
    display.cardColor = $("cardColor").value;
    display.cardRadius = Number($("cardRadius").value);
    display.weatherFx = $("weatherFx").value;
    display.hamsterFps = Number($("hamsterFps").value);
    display.globeFps = Number($("globeFps").value);
    display.weatherFxLevel = Number($("weatherFxLevel").value);
    display.burnInShiftEnabled = $("burnIn").checked;
    display.voiceEnabled = $("voiceEnabled").checked;
    display.fullscreenShiftEnabled = $("fullscreenShift").checked;
    display.normalBrightness = Number($("normalBrightness").value) / 100;
    display.idleDimEnabled = $("idleDimEnabled").checked;
    display.idleDimAfterSeconds = Number($("idleDimAfter").value);
    display.idleDimBrightness = Number($("idleDimBrightness").value) / 100;
    display.clockAlign = $("clockAlign").value;
    display.clockDateFormat = $("clockDateFormat").value;
    display.hourlyMode = $("hourlyMode").value;
    display.language = $("language").value;
    display.cardLayout = LS.L.saved;
    display.cardLayoutPortrait = LS.P.saved;
    // data-w の付いたチェックボックスはすべて display の真偽値
    var boxes = document.querySelectorAll("input[data-w]");
    for (var i = 0; i < boxes.length; i++) display[boxes[i].getAttribute("data-w")] = boxes[i].checked;
    // 天気の項目は並び順も意味を持つので、チェックボックスが置かれている順のまま配列にする
    var wx = document.querySelectorAll("input[data-wx]");
    display.weatherFields = [];
    for (var j = 0; j < wx.length; j++) if (wx[j].checked) display.weatherFields.push(wx[j].getAttribute("data-wx"));

    // プライバシーモードで伏せるカード（並びは配置の順）
    var pv = document.querySelectorAll("select[data-pv]");
    display.privacyCards = [];
    display.privacyMasked = [];
    for (var p = 0; p < pv.length; p++) {
      if (pv[p].value === "hide") display.privacyCards.push(pv[p].getAttribute("data-pv"));
      else if (pv[p].value === "mask") display.privacyMasked.push(pv[p].getAttribute("data-pv"));
    }
    display.privacyAuto = {
      scheduleFrom: $("privacyFrom").value.trim(),
      scheduleTo: $("privacyTo").value.trim(),
      autoOffMinutes: parseInt($("privacyAutoOff").value, 10) || 0
    };

    var units = copy(config.units);
    units.clock24h = $("clock24").value === "true";
    units.temperature = $("tempUnit").value;
    units.wind = $("windUnit").value;
    units.showSeconds = $("showSeconds").checked;

    var notifications = copy(config.notifications);
    notifications.disasterSound = $("disasterSound").checked;
    notifications.chargingSound = $("chargingSound").checked;
    notifications.disasterTone = $("disasterTone").value;
    notifications.chargingTone = $("chargingTone").value;
    notifications.timerTone = $("timerTone").value;
    NOTICE_KEYS.forEach(function (k) {
      notifications[k + "Enabled"] = $(k + "Enabled").checked;
      notifications[k + "Tone"] = $(k + "Tone").value;
    });
    notifications.batteryLowPercent = Number($("batteryLowPercent").value);
    notifications.batteryHotC = Number($("batteryHotC").value);
    notifications.rainMinutes = Number($("rainMinutes").value);
    notifications.volume = Number($("noticeVolume").value) / 100;

    var urls = [];
    var lines = $("feedUrls").value.split("\n");
    for (var k = 0; k < lines.length; k++) if (lines[k].trim()) urls.push(lines[k].trim());

    var stocks = [];
    var stockLines = $("stocksSymbols").value.split("\n");
    for (var s = 0; s < stockLines.length; s++) {
      var line = stockLines[s].trim();
      if (!line) continue;
      var symbol = line.split(/\s+/)[0];
      stocks.push({ symbol: symbol, label: line.slice(symbol.length).trim() || symbol });
    }

    var builtins = [];
    var cds = document.querySelectorAll("input[data-cd]");
    for (var c = 0; c < cds.length; c++) if (cds[c].checked) builtins.push(cds[c].getAttribute("data-cd"));
    var custom = [];
    var cdLines = $("countdownCustom").value.split("\n");
    for (var e = 0; e < cdLines.length; e++) {
      // アプリの Countdown.parseLines と同じ形:「名前 日付（時刻）」
      var m = /^(.+?)\s+(\d{1,4}[-/]\d{1,2}(?:[-/]\d{1,2})?(?:\s+\d{1,2}:\d{2})?)$/.exec(cdLines[e].trim());
      if (m) custom.push({ name: m[1].trim(), date: m[2].trim() });
    }

    var train = { enabled: $("trainEnabled").checked, railways: trainSelected.slice() };
    if ($("trainToken").value) train.token = $("trainToken").value;
    if ($("trainChallengeToken").value) train.challengeToken = $("trainChallengeToken").value;

    var calendar = {
      enabled: $("calendarEnabled").checked,
      mode: $("calendarMode").value,
      appleId: $("calendarAppleId").value.trim(),
      daysAhead: Number($("calendarDays").value) || 7
    };
    if ($("calendarPassword").value) calendar.password = $("calendarPassword").value;
    if ($("calendarIcsUrl").value) calendar.icsUrl = $("calendarIcsUrl").value;

    var photos = {
      enabled: $("photosEnabled").checked,
      intervalSec: Number($("photosInterval").value) || 60,
      shuffle: $("photosShuffle").checked,
      screensaverStyle: $("photosStyle").value
    };
    if ($("photosUrl").value) photos.albumUrl = $("photosUrl").value;

    var memo = {
      enabled: $("memoEnabled").checked,
      endpoint: $("memoEndpoint").value.trim(),
      pollIntervalMs: Number($("memoInterval").value) * 1000
    };
    // 空のままなら既存のトークンを変えない
    if ($("memoToken").value) memo.token = $("memoToken").value;

    var ships = {};
    if ($("shipKey").value) ships.apiKey = $("shipKey").value;
    var github = {
      user: $("githubUser").value.trim(),
      days: Number($("githubDays").value) || 30,
      showCommits: $("githubShowCommits").checked,
      showPulls: $("githubShowPulls").checked,
      showIssues: $("githubShowIssues").checked,
      showProfile: $("githubShowProfile").checked,
      showGraph: $("githubShowGraph").checked,
      showRepos: $("githubShowRepos").checked
    };
    if ($("githubToken").value) github.token = $("githubToken").value;
    var home = {
      intervalMin: Number($("homeInterval").value) || 5,
      hidden: homeHidden.slice()
    };
    if ($("homeRemoToken").value) home.remoToken = $("homeRemoToken").value;
    if ($("homeSbToken").value) home.switchbotToken = $("homeSbToken").value;
    if ($("homeSbSecret").value) home.switchbotSecret = $("homeSbSecret").value;

    return {
      settings: {
        location: pendingLocation || config.location,
        units: units,
        display: display,
        disaster: { enabled: $("disasterEnabled").checked, minIntensity: $("minIntensity").value, quakeAlert: $("quakeAlert").checked, quakeAlertLevel: Number($("quakeAlertLevel").value) },
        feed: { enabled: $("feedEnabled").checked, urls: urls, maxItems: Number($("feedMax").value), showSummary: $("feedShowSummary").checked, autoPageSec: Number($("feedAutoPage").value) },
        notifications: notifications,
        stocks: { symbols: stocks, range: $("stocksRange").value },
        countdown: { builtins: builtins, custom: custom },
        crypto: {
          coin: $("cryptoCoin").value === "custom" ? $("cryptoCustomId").value.trim().toLowerCase() : $("cryptoCoin").value,
          currency: $("cryptoCurrency").value,
          range: $("cryptoRange").value,
          chart: $("cryptoChart").value,
          intervalMin: Number($("cryptoInterval").value) || 10
        }
      },
      train: train,
      calendar: calendar,
      photos: photos,
      memo: memo,
      ships: ships,
      github: github,
      home: home,
      widgets: window.DashWidgets.collect(),
      spotify: { enabled: $("spotifyEnabled").checked, clientId: $("spotifyClientId").value.trim(), saveLyrics: $("spotifySaveLyrics").checked }
    };
  }

  function isDirty() {
    return config !== null && JSON.stringify(collect()) !== baseline;
  }

  function updateDirty() {
    var dirty = isDirty();
    $("saveAll").disabled = !dirty || saving;
    $("saveAll").textContent = dirty ? L("全て保存", "Save all") : L("変更はありません", "No changes");
    if (dirty) setStatus("saveStatus", L("未保存の変更があります", "You have unsaved changes"), "warn");
    else if ($("saveStatus").className.indexOf("warn") >= 0) setStatus("saveStatus", "");
  }

  document.addEventListener("input", updateDirty);
  document.addEventListener("change", updateDirty);

  // 未保存のままタブを閉じる・再読み込みする前に確かめる（文言はブラウザが決める）
  window.addEventListener("beforeunload", function (e) {
    if (!isDirty()) return;
    e.preventDefault();
    e.returnValue = L("未保存の変更があります。", "You have unsaved changes.");
  });

  // ---------------------------------------------------------------- 描画

  function renderDots() {
    var dots = document.querySelectorAll(".dot[data-w]");
    for (var i = 0; i < dots.length; i++) {
      dots[i].classList.toggle("off", config.display[dots[i].getAttribute("data-w")] === false);
    }
  }

  function render() {
    var d = config.display, u = config.units, n = config.notifications || {};
    fillSelect("accent", config.choices.accents);
    fillSelect("disasterTone", config.choices.tones);
    fillSelect("chargingTone", config.choices.tones);
    fillSelect("timerTone", config.choices.tones);
    fillSelect("cardColor", config.choices.cardColors || [{ value: "", label: L("既定", "Default") }]);
    NOTICE_KEYS.forEach(function (k) {
      fillSelect(k + "Tone", config.choices.tones);
      $(k + "Enabled").checked = n[k + "Enabled"] !== false;
      if (n[k + "Tone"]) $(k + "Tone").value = n[k + "Tone"];
    });
    $("batteryLowPercent").value = String(n.batteryLowPercent || 20);
    $("batteryHotC").value = String(n.batteryHotC || 40);
    $("rainMinutes").value = String(n.rainMinutes || 30);

    $("accent").value = d.accent;
    $("theme").value = d.theme || "dark";
    $("cardColor").value = d.cardColor || "";
    $("cardOpacity").value = Math.round((d.cardOpacity == null ? 0.6 : d.cardOpacity) * 100);
    $("cardRadius").value = d.cardRadius == null ? 18 : d.cardRadius;
    $("weatherFx").value = d.weatherFx || "off";
    $("hamsterFps").value = String(d.hamsterFps || 15);
    $("globeFps").value = String(d.globeFps || 10);
    $("weatherFxLevel").value = d.weatherFxLevel || 2;
    renderWallpaper();
    $("burnIn").checked = d.burnInShiftEnabled;
    $("voiceEnabled").checked = !!d.voiceEnabled;
    $("fullscreenShift").checked = d.fullscreenShiftEnabled !== false;
    $("normalBrightness").value = Math.round(d.normalBrightness * 100);
    $("idleDimEnabled").checked = d.idleDimEnabled !== false;
    $("idleDimAfter").value = d.idleDimAfterSeconds;
    $("idleDimBrightness").value = Math.round(d.idleDimBrightness * 100);

    pendingLocation = null;
    renderPlace();

    $("clock24").value = String(u.clock24h);
    $("showSeconds").checked = u.showSeconds;
    $("tempUnit").value = u.temperature;
    $("windUnit").value = u.wind;
    $("clockAlign").value = d.clockAlign || "left";
    $("clockDateFormat").value = d.clockDateFormat || "ja";
    $("hourlyMode").value = d.hourlyMode || "both";
    $("language").value = d.language || "ja";

    var st = config.stocks || { symbols: [], range: "1d" };
    $("stocksSymbols").value = st.symbols.map(function (x) { return x.symbol + " " + x.label; }).join("\n");
    $("stocksRange").value = st.range;
    var cr = config.crypto || { coin: "bitcoin", currency: "jpy", range: "1" };
    // 一覧に無い通貨は「その他」にして ID を入力欄へ
    var listed = !!$("cryptoCoin").querySelector('option[value="' + cr.coin + '"]') && cr.coin !== "custom";
    $("cryptoCoin").value = listed ? cr.coin : "custom";
    $("cryptoCustomId").value = listed ? "" : cr.coin;
    $("cryptoCustomField").style.display = listed ? "none" : "";
    $("cryptoCurrency").value = cr.currency;
    $("cryptoRange").value = cr.range;
    $("cryptoChart").value = cr.chart || "line";
    $("cryptoInterval").value = String(cr.intervalMin || 10);
    var cd = config.countdown || { builtins: [], custom: [] };
    var cds = document.querySelectorAll("input[data-cd]");
    for (var c = 0; c < cds.length; c++) cds[c].checked = cd.builtins.indexOf(cds[c].getAttribute("data-cd")) >= 0;
    $("countdownCustom").value = cd.custom.map(function (x) { return x.name + " " + x.date; }).join("\n");

    var tr = config.train || {};
    $("trainEnabled").checked = !!tr.enabled;
    $("trainToken").value = "";
    $("trainToken").placeholder = tr.tokenSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    $("trainChallengeToken").value = "";
    $("trainChallengeToken").placeholder = tr.challengeTokenSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    trainSelected = (tr.railways || []).slice();
    renderRailways();

    var cal = config.calendar || {};
    $("calendarEnabled").checked = !!cal.enabled;
    $("calendarMode").value = cal.mode || "caldav";
    $("calendarAppleId").value = cal.appleId || "";
    $("calendarPassword").value = "";
    $("calendarPassword").placeholder = cal.passwordSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : "xxxx-xxxx-xxxx-xxxx";
    $("calendarIcsUrl").value = "";
    $("calendarIcsUrl").placeholder = cal.icsUrlSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : "webcal://p00-caldav.icloud.com/published/2/…";
    $("calendarDays").value = cal.daysAhead || 7;
    renderCalendarMode();

    var ph = config.photos || {};
    $("photosEnabled").checked = !!ph.enabled;
    $("photosUrl").value = "";
    $("photosUrl").placeholder = ph.albumUrlSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : "https://photos.icloud.com/shared/album/…";
    $("photosInterval").value = String(ph.intervalSec || 60);
    $("photosShuffle").checked = ph.shuffle !== false;
    $("photosStyle").value = ph.screensaverStyle || "plain";

    var sh = config.ships || {};
    $("shipKey").value = "";
    $("shipKey").placeholder = sh.apiKeySet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    var gh = config.github || {};
    $("githubUser").value = gh.user || "";
    $("githubToken").value = "";
    $("githubToken").placeholder = gh.tokenSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    $("githubDays").value = String(gh.days || 30);
    $("githubShowCommits").checked = gh.showCommits !== false;
    $("githubShowPulls").checked = gh.showPulls !== false;
    $("githubShowIssues").checked = !!gh.showIssues;
    $("githubShowProfile").checked = gh.showProfile !== false;
    $("githubShowGraph").checked = gh.showGraph !== false;
    $("githubShowRepos").checked = gh.showRepos !== false;
    var hm = config.home || {};
    $("homeRemoToken").value = "";
    $("homeSbToken").value = "";
    $("homeSbSecret").value = "";
    $("homeRemoToken").placeholder = hm.remoSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    $("homeSbToken").placeholder = hm.switchbotSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    $("homeSbSecret").placeholder = hm.switchbotSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定", "Not set");
    $("homeInterval").value = String(hm.intervalMin || 5);
    homeHidden = (hm.hidden || []).slice();

    var pvBox = $("privacyCards");
    pvBox.innerHTML = "";
    (config.choices.cards || []).forEach(function (c) {
      var lab = document.createElement("label");
      lab.className = "toggle";
      var sel = document.createElement("select");
      sel.setAttribute("data-pv", c.id);
      [["", L("そのまま", "Show")], ["mask", L("ぼかす", "Blur")], ["hide", L("全部伏せる", "Hide")]].forEach(function (o) {
        var op = document.createElement("option");
        op.value = o[0];
        op.textContent = o[1];
        sel.appendChild(op);
      });
      sel.value = (d.privacyCards || []).indexOf(c.id) >= 0 ? "hide" : ((d.privacyMasked || []).indexOf(c.id) >= 0 ? "mask" : "");
      lab.appendChild(sel);
      lab.appendChild(document.createTextNode(" " + c.label));
      pvBox.appendChild(lab);
    });
    var pa = d.privacyAuto || {};
    $("privacyFrom").value = pa.scheduleFrom || "";
    $("privacyTo").value = pa.scheduleTo || "";
    $("privacyAutoOff").value = String(pa.autoOffMinutes || 0);
    var wx = document.querySelectorAll("input[data-wx]");
    for (var w = 0; w < wx.length; w++) wx[w].checked = d.weatherFields.indexOf(wx[w].getAttribute("data-wx")) >= 0;
    var boxes = document.querySelectorAll("input[data-w]");
    for (var i = 0; i < boxes.length; i++) boxes[i].checked = d[boxes[i].getAttribute("data-w")] !== false;
    renderDots();

    $("disasterEnabled").checked = config.disaster.enabled;
    $("minIntensity").value = config.disaster.minIntensity;
    $("quakeAlert").checked = !!config.disaster.quakeAlert;
    $("quakeAlertLevel").value = String(config.disaster.quakeAlertLevel || 4);

    $("feedEnabled").checked = config.feed.enabled;
    $("feedUrls").value = (config.feed.urls || []).join("\n");
    $("feedMax").value = config.feed.maxItems;
    $("feedShowSummary").checked = config.feed.showSummary !== false;
    $("feedAutoPage").value = String(config.feed.autoPageSec == null ? 15 : config.feed.autoPageSec);

    $("memoEnabled").checked = config.memo.enabled;
    $("memoEndpoint").value = config.memo.endpoint;
    $("memoInterval").value = Math.round(config.memo.pollIntervalMs / 1000);
    $("memoToken").value = "";
    $("memoToken").placeholder = config.memo.tokenSet ? L("設定済み（変更する場合のみ入力）", "Set (enter only to change)") : L("未設定 — Worker の DEVICE_TOKEN と同じ値", "Not set — same value as the Worker's DEVICE_TOKEN");

    var sp = config.spotify || {};
    $("spotifyEnabled").checked = !!sp.enabled;
    $("spotifyClientId").value = sp.clientId || "";
    $("spotifySaveLyrics").checked = sp.saveLyrics !== false;
    renderSpotify();

    $("disasterSound").checked = n.disasterSound !== false;
    $("chargingSound").checked = n.chargingSound !== false;
    $("disasterTone").value = n.disasterTone;
    $("chargingTone").value = n.chargingTone;
    $("timerTone").value = n.timerTone;
    $("noticeVolume").value = Math.round((n.volume == null ? 0.7 : n.volume) * 100);

    renderLan();
    updateRangeLabels();
    window.DashWidgets.render(config);
    LS.L.saved = copyRows(d.cardLayout || []);
    LS.P.saved = copyRows(d.cardLayoutPortrait || []);
    baseline = JSON.stringify(collect());
    updateDirty();
    checkLayout(collect().settings.display, collect().settings.display, true);
  }

  /** 地点の名前（英語のときは英語の名前。Kotlin の LocationConfig.displayName と同じ。市町村の英語名は端末の状態から）。 */
  var areaNameEn = null;
  function placeName(loc) {
    if (LANG !== "en") return loc.name;
    return loc.nameEn || (!loc.configured ? "Tokyo" : null) || areaNameEn || loc.name;
  }

  function renderPlace() {
    var loc = config.location;
    $("locNow").textContent = L("現在の設定地点: ", "Current location: ") + placeName(loc) + L("（", " (") + loc.timezone + L("）", ")");
    setStatus("placeStatus", pendingLocation ? L("選択中: ", "Selected: ") + placeName(pendingLocation) + L(" — 「全て保存」で反映されます", " — applied when you Save all") : "", pendingLocation ? "warn" : "");
    $("weatherPlace").textContent = placeName(loc);
  }

  /** 連携はタブレット本体か USB の PC から（Spotify の折り返し先が 127.0.0.1 固定のため）。 */
  function renderSpotify() {
    var sp = config.spotify || {};
    var local = location.hostname === "127.0.0.1" || location.hostname === "localhost";
    var saved = !!sp.clientId && $("spotifyClientId").value.trim() === sp.clientId;
    $("spotifyConnect").disabled = !saved || !local;
    $("spotifyDisconnect").disabled = !sp.connected;
    setStatus("spotifyLink", sp.connected
      ? L("連携済み", "Connected")
      : !local ? L("連携はタブレット本体か、USB でつないだ PC のブラウザから行ってください", "Connect from the tablet itself or a browser on a USB-connected PC")
        : saved ? L("未連携 —「Spotify と連携」を押してください", "Not connected — press \"Connect Spotify\"") : L("Client ID を入力して「全て保存」すると連携できます", "Enter a Client ID and press Save all to connect"));
  }

  function renderLan() {
    var on = config.lan.enabled;
    $("lanToggle").textContent = on ? L("LAN 公開を無効にする", "Disable LAN access") : L("LAN 公開を有効にする", "Enable LAN access");
    var url = device && device.lanUrl;
    setStatus("lanStatus", on
      ? (url ? L("公開中 — 他の端末のブラウザで ", "Shared — open ") + url + L(" を開き、PIN でログインしてください（スマホのリモコンは " + url.replace("/settings", "/remote") + "）", " in a browser on another device and sign in with the PIN (phone remote: " + url.replace("/settings", "/remote") + ")") : L("公開中 — Wi-Fi の IP アドレスを取得できません", "Shared — can't get the Wi-Fi IP address"))
      : (config.lan.pinSet ? L("この端末と USB の PC からだけ開けます（PIN 設定済み）", "Only this device and a USB-connected PC can open it (PIN set)") : L("この端末と USB の PC からだけ開けます（PIN 未設定）", "Only this device and a USB-connected PC can open it (no PIN)")),
      on ? "ok" : "");
  }

  function updateRangeLabels() {
    $("normalBrightnessValue").textContent = $("normalBrightness").value + "%";
    $("idleDimBrightnessValue").textContent = $("idleDimBrightness").value + "%";
    $("noticeVolumeValue").textContent = $("noticeVolume").value + "%";
    $("cardOpacityValue").textContent = $("cardOpacity").value + "%";
    $("cardRadiusValue").textContent = $("cardRadius").value + " dp";
    $("weatherFxLevelValue").textContent = $("weatherFxLevel").value;
    var cards = document.querySelectorAll(".radius-card");
    for (var i = 0; i < cards.length; i++) cards[i].style.borderRadius = $("cardRadius").value + "px";
  }
  $("normalBrightness").addEventListener("input", updateRangeLabels);
  $("idleDimBrightness").addEventListener("input", updateRangeLabels);
  $("noticeVolume").addEventListener("input", updateRangeLabels);
  $("cardOpacity").addEventListener("input", updateRangeLabels);
  $("cardRadius").addEventListener("input", updateRangeLabels);
  $("weatherFxLevel").addEventListener("input", updateRangeLabels);
  $("spotifyClientId").addEventListener("input", renderSpotify);

  function renderDevice() {
    var on = device.launcherHomeEnabled;
    $("launcherToggle").textContent = on ? L("ホームアプリ登録を解除", "Unregister as home app") : L("ホームアプリとして登録", "Register as home app");
    setStatus("launcherStatus", on
      ? L("登録済み — 端末の既定ホームアプリに Dashboard を選べます", "Registered — you can choose Dashboard as the default home app")
      : L("未登録 — 再起動後は手動でアプリを開く必要があります", "Not registered — open the app manually after a restart"));
    $("access").textContent = L("待受 ", "Listening ") + device.boundHost + ":" + device.port + L(" ／ 有効セッション ", " / active sessions ") + device.activeSessions;
    renderLan();
  }

  function loadDevice() {
    return api("/api/device").then(function (d) { device = d; renderDevice(); });
  }

  /** 警報・注意報の地域は、天気の地点から端末が自動で決める。 */
  function loadDisasterArea() {
    return api("/api/state").then(function (s) {
      var d = (s && s.disaster) || {};
      var text;
      if (!config.disaster.enabled) text = L("防災情報の取得が無効です", "Fetching disaster information is off");
      else if (!d.available) text = L("まだ取得できていません", "Not fetched yet");
      else if (!d.areaName) text = L("天気の地点から市町村を決められません。「場所」で国内の地点を選んでください", "Can't determine a municipality from your location. Choose a location in Japan under \"Location\"");
      else text = LANG === "en" ? [d.areaNameEn || d.areaName, d.officeNameEn || d.officeName].filter(Boolean).join(", ") : [d.officeName, d.areaName].filter(Boolean).join(" ");
      areaNameEn = d.areaNameEn || null;
      renderPlace();
      $("disasterArea").textContent = text;

      var cal = (s && s.calendar) || {};
      if (!config.calendar || !config.calendar.enabled) setStatus("calendarStatus", L("取得は無効です", "Fetching is off"));
      else if (cal.lastError) setStatus("calendarStatus", L("エラー: ", "Error: ") + cal.lastError, "err");
      else if (cal.fetchedAt > 0) setStatus("calendarStatus", L("取得できています（", "Fetching OK (") + (cal.events || []).length + L(" 件）", " events)"), "ok");
      else setStatus("calendarStatus", L("まだ取得していません —「全て保存」のあと少し待ってください", "Not fetched yet — wait a moment after Save all"));

      var ph = (s && s.photos) || {};
      if (!config.photos || !config.photos.enabled) setStatus("photosStatus", L("取得は無効です", "Fetching is off"));
      else if (ph.lastError) setStatus("photosStatus", L("エラー: ", "Error: ") + ph.lastError, "err");
      else if (ph.fetchedAt > 0) setStatus("photosStatus", L("取得できています（", "Fetching OK (") + (ph.albumName || L("アルバム", "album")) + "、" + ph.count + L(" 枚）", " photos)"), "ok");
      else setStatus("photosStatus", L("まだ取得していません —「全て保存」のあと少し待ってください（カードを表示しているときだけ取得します）", "Not fetched yet — wait a moment after Save all (fetched only while the card is shown)"));

      var gs = (s && s.github) || {};
      if (!config.github || !config.github.user) setStatus("githubStatus", L("ユーザー名を入れて「全て保存」してください", "Enter a user name and press Save all"));
      else if (!config.display.showGithub) setStatus("githubStatus", L("カードを表示しているときだけ取得します", "Fetched only while the card is shown"));
      else if (gs.lastError && !gs.fetchedAt) setStatus("githubStatus", L("エラー: ", "Error: ") + gs.lastError, "err");
      else if (gs.fetchedAt > 0) setStatus("githubStatus", L("取得できています", "Fetching OK") + (gs.lastError ? " (" + gs.lastError + ")" : ""), gs.lastError ? "warn" : "ok");
      else setStatus("githubStatus", L("まだ取得していません —「全て保存」のあと少し待ってください", "Not fetched yet — wait a moment after Save all"));

      var hs = (s && s.home) || {};
      renderHomeDevices(hs.devices || []);
      if (!config.home || (!config.home.remoSet && !config.home.switchbotSet)) setStatus("homeStatus", L("トークンを入れて「全て保存」してください", "Enter a token and press Save all"));
      else if (!config.display.showHome) setStatus("homeStatus", L("カードを表示しているときだけ取得します", "Fetched only while the card is shown"));
      else if (hs.lastError && !hs.fetchedAt) setStatus("homeStatus", L("エラー: ", "Error: ") + hs.lastError, "err");
      else if (hs.fetchedAt > 0) setStatus("homeStatus", L("取得できています（", "Fetching OK (") + (hs.devices || []).length + L(" 台）", " devices)") + (hs.lastError ? " (" + hs.lastError + ")" : ""), hs.lastError ? "warn" : "ok");
      else setStatus("homeStatus", L("まだ取得していません —「全て保存」のあと少し待ってください", "Not fetched yet — wait a moment after Save all"));

      var tr = (s && s.train) || {};
      if (!config.train || !config.train.enabled) setStatus("trainStatus", L("取得は無効です", "Fetching is off"));
      else if (tr.fetchedAt > 0) setStatus("trainStatus", L("取得できています", "Fetching OK") + (tr.lastError ? L("（一部エラー: ", " (partial error: ") + tr.lastError + L("）", ")") : ""), tr.lastError ? "warn" : "ok");
      else if (tr.lastError) setStatus("trainStatus", L("エラー: ", "Error: ") + tr.lastError, "err");
      else setStatus("trainStatus", L("まだ取得していません —「全て保存」のあと少し待ってください", "Not fetched yet — wait a moment after Save all"));
    }).catch(function () { $("disasterArea").textContent = L("取得できません", "Unavailable"); });
  }

  // ---------------------------------------------------------------- 予定表・運行情報

  function renderCalendarMode() {
    var ics = $("calendarMode").value === "ics";
    $("calendarCaldav").style.display = ics ? "none" : "";
    $("calendarIcs").style.display = ics ? "" : "none";
  }
  $("calendarMode").addEventListener("change", renderCalendarMode);

  // 暗号通貨: 「その他」を選んだときだけ ID の入力欄を出す
  $("cryptoCoin").addEventListener("change", function () {
    $("cryptoCustomField").style.display = this.value === "custom" ? "" : "none";
  });

  /** 路線の一覧（事業者ごと）。選んだ路線は trainSelected に持つ。 */
  function renderRailways() {
    var box = $("trainRailways");
    box.innerHTML = "";
    var group = "";
    for (var i = 0; i < railwayChoices.length; i++) {
      var r = railwayChoices[i];
      if (r.operator !== group) {
        group = r.operator;
        var head = document.createElement("div");
        head.className = "hint";
        head.style.width = "100%";
        head.textContent = group;
        box.appendChild(head);
      }
      var label = document.createElement("label");
      label.className = "toggle";
      var input = document.createElement("input");
      input.type = "checkbox";
      input.checked = trainSelected.indexOf(r.id) >= 0;
      input.setAttribute("data-rw", r.id);
      input.addEventListener("change", function () {
        var id = this.getAttribute("data-rw");
        if (this.checked) {
          if (trainSelected.length >= 12) { this.checked = false; setStatus("trainListStatus", L("選べるのは 12 路線までです", "You can choose up to 12 lines"), "warn"); return; }
          if (trainSelected.indexOf(id) < 0) trainSelected.push(id);
        } else {
          trainSelected = trainSelected.filter(function (x) { return x !== id; });
        }
        updateDirty();
      });
      label.appendChild(input);
      label.appendChild(document.createTextNode(" " + r.title));
      box.appendChild(label);
    }
    if (!railwayChoices.length && trainSelected.length) {
      setStatus("trainListStatus", L("選択中の路線: ", "Selected lines: ") + trainSelected.length + L(" 路線（一覧を読み込むと変更できます）", " (load the list to change)"));
    }
  }

  function loadRailways() {
    return api("/api/train/railways").then(function (list) { railwayChoices = list || []; renderRailways(); });
  }

  $("trainReload").addEventListener("click", function () {
    setStatus("trainListStatus", L("読み込み中…", "Loading…"));
    api("/api/train/railways/reload", { method: "POST", body: "{}" })
      .then(function (list) {
        railwayChoices = list || [];
        renderRailways();
        setStatus("trainListStatus", railwayChoices.length + L(" 路線を読み込みました", " lines loaded"), "ok");
      })
      .catch(function (e) { setStatus("trainListStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  $("trainClear").addEventListener("click", function () {
    trainSelected = [];
    renderRailways();
    updateDirty();
  });

  // ---------------------------------------------------------------- カードの数

  // ---------------------------------------------------------------- カードの配置

  function cardInfo(id) {
    var cards = config.choices.cards || [];
    for (var i = 0; i < cards.length; i++) if (cards[i].id === id) return cards[i];
    return { id: id, label: id, span: 6, min: 1 };
  }

  function copyRows(rows) {
    return rows.map(function (row) {
      return row.map(function (x) { return { card: x.card, span: x.span, height: x.height || 1 }; });
    });
  }

  function renderHomeDevices(devices) {
    var root = $("homeDevices");
    root.innerHTML = "";
    $("homeDevicesHint").style.display = devices.length ? "none" : "";
    devices.forEach(function (d) {
      var key = d.service + ":" + d.id;
      var label = document.createElement("label");
      label.className = "toggle";
      var box = document.createElement("input");
      box.type = "checkbox";
      box.checked = homeHidden.indexOf(key) < 0;
      box.addEventListener("change", function () {
        homeHidden = homeHidden.filter(function (k) { return k !== key; });
        if (!box.checked) homeHidden.push(key);
        updateDirty();
      });
      label.appendChild(box);
      label.appendChild(document.createTextNode(" " + d.name + " (" + d.kind + ")"));
      root.appendChild(label);
    });
  }

  /**
   * タブレットに配置を合わせ直してもらう（判定と並べ方はアプリの CardLayout.adjust と同じ）。
   * 収まるならその配置を下書きにし、収まらないなら false を返す。[keep] のときは保存する配置を変えず、描く並びだけ受け取る。
   */
  function checkLayout(before, after, keep) {
    return api("/api/layout/check", { method: "POST", body: JSON.stringify({ before: before, after: after }) })
      .then(function (r) {
        if (!r.ok) return r;
        if (!keep) {
          LS.L.saved = copyRows(r.layout || []);
          LS.P.saved = copyRows(r.layoutPortrait || []);
        }
        LS.L.rows = copyRows(r.rows || []);
        LS.P.rows = copyRows(r.rowsPortrait || []);
        LS.L.auto = r.autoMessage || null;
        LS.P.auto = null;
        renderLayout();
        updateDirty();
        return r;
      });
  }

  var COLUMNS = 24;
  function layoutLimit() {
    var c = config.choices || {};
    return layoutMode === "P" ? (c.portraitRows || 8) : (c.layoutRows || 4);
  }
  /** 向きごとの最小の幅（アプリの CardLayout.minSpan と同じ。縦向きは 1.7 倍の切り上げ） */
  function minOf(id) {
    var min = cardInfo(id).min;
    return layoutMode === "P" ? Math.min(COLUMNS, Math.floor((min * 170 + 99) / 100)) : min;
  }
  /** 向きごとの既定の幅（アプリの CardLayout.defaultSpan と同じ。縦向きは半分、時間別予報だけ全幅） */
  function defSpan(id) {
    return layoutMode === "P" ? (id === "HOURLY" ? COLUMNS : COLUMNS / 2) : cardInfo(id).span;
  }

  /**
   * 各カードの位置（アプリの CardLayout.positions と同じ）。行の中では左から詰め、上の行から縦に伸びてきたカードの列は飛ばす。
   * 右端を越えるカードか、[limit] 行より下へ伸びるカードがあれば null。
   */
  function positions(rows, limit) {
    var blocked = {};
    var out = [];
    for (var r = 0; r < rows.length; r++) {
      var x = 0;
      for (var i = 0; i < rows[r].length; i++) {
        var t = rows[r][i];
        var h = t.height || 1;
        if (r + h > limit) return null;
        for (;;) {
          var hit = -1;
          for (var q = r; q < r + h; q++) {
            (blocked[q] || []).forEach(function (b) { if (b[0] < x + t.span && x < b[1]) hit = Math.max(hit, b[1]); });
          }
          if (hit < 0) break;
          x = hit;
        }
        if (x + t.span > COLUMNS) return null;
        out.push({ card: t.card, row: r, index: i, col: x, span: t.span, height: h });
        for (var below = r + 1; below < r + h; below++) (blocked[below] = blocked[below] || []).push([x, x + t.span]);
        x += t.span;
      }
    }
    return out;
  }
  function fits(rows) { return positions(rows, layoutLimit()) !== null; }
  function flat(rows) { return copyRows(rows).map(function (row) { return row.map(function (x) { x.height = 1; return x; }); }); }
  function placedOf(rows) { return positions(rows, Infinity) || positions(flat(rows), Infinity); }

  /** [r] 行目に並べられる列の数（上の行から縦に伸びてきたカードの分を除く）。 */
  function capacity(rows, r) {
    var used = 0;
    for (var q = 0; q < Math.min(r, rows.length); q++) {
      rows[q].forEach(function (x) { if (q + (x.height || 1) > r) used += x.span; });
    }
    return COLUMNS - used;
  }

  /**
   * 行の [index] 番目のカードの右の壁を [delta] 列動かす（アプリの CardLayout.resize と同じ）。
   * 右へ: 右隣を最小の幅まで縮め、足りなければ行の右端の空きを使う。左へ: 自分を最小の幅まで縮め、その分を右隣へ渡す。
   */
  function resizeRow(row, index, delta) {
    var out = copyRows([row])[0];
    var next = index + 1;
    var total = function () { return out.reduce(function (a, x) { return a + x.span; }, 0); };
    if (delta > 0) {
      var grow = delta;
      if (next < out.length) {
        var take = Math.max(0, Math.min(grow, out[next].span - minOf(out[next].card)));
        out[next].span -= take;
        out[index].span += take;
        grow -= take;
      }
      out[index].span += Math.max(0, Math.min(grow, COLUMNS - total()));
    } else if (delta < 0) {
      var shrink = Math.max(0, Math.min(-delta, out[index].span - minOf(out[index].card)));
      out[index].span -= shrink;
      if (next < out.length) out[next].span += shrink;
    }
    return out;
  }

  /** 幅を変える。縦に伸ばしたカードとぶつかるなら、ぶつからない所までにとどめる。 */
  function resizeIn(rows, r, index, delta) {
    for (var step = delta; step !== 0; step -= Math.sign(step)) {
      var next = copyRows(rows);
      next[r] = resizeRow(rows[r], index, step);
      if (fits(next)) return next;
    }
    return rows;
  }

  /** 高さを [height] 行にする（アプリの CardLayout.setHeight と同じ）。下の行に空きが足りなければ、入る所までにとどめる。 */
  function setHeight(rows, r, index, height) {
    var now = rows[r][index].height || 1;
    var h = Math.max(1, Math.min(height, layoutLimit() - r));
    while (h !== now) {
      var next = copyRows(rows);
      next[r][index].height = h;
      if (fits(next)) return next;
      h += h > now ? -1 : 1;
    }
    return rows;
  }

  /** 末尾の空の行を落とす（途中の空の行は、4 行のどこに置いたかを保つため残す）。 */
  function trimRows(rows) {
    var out = rows.slice();
    while (out.length && !out[out.length - 1].length) out.pop();
    return out;
  }

  /**
   * 行の [at] 番目に [card] を入れる（アプリの CardLayout.squeeze と同じ）。空きが最小の幅に足りなければ、
   * ほかのカードを最小の幅を超えている分の多い順に 1 列ずつ縮め、そのあと [want] 列になるまで少しずつ分けてもらう。
   */
  function squeezeRow(row, card, want, at, height, cap) {
    var out = copyRows([row])[0];
    var min = minOf(card);
    var excess = function (x) { return x.span - minOf(x.card); };
    var widest = function () { return out.slice().sort(function (p, q) { return excess(q) - excess(p); })[0]; };
    var total = function () { return out.reduce(function (a, x) { return a + x.span; }, 0); };
    while (cap - total() < min) widest().span--;
    var span = min;
    while (span < want) {
      if (cap - total() - span > 0) { span++; continue; }
      var w = widest();
      if (!w || excess(w) <= span - min + 1) break;
      w.span--;
      span++;
    }
    out.splice(Math.max(0, Math.min(at, out.length)), 0, { card: card, span: span, height: height });
    return out;
  }

  /** 行 [toRow] の [toIndex] 番目に [tile] を入れる（アプリの CardLayout.putAt と同じ）。入らなければ null。 */
  function putAt(rows, tile, toRow, toIndex) {
    var grid = copyRows(rows);
    while (grid.length <= toRow) grid.push([]);
    var target = grid[toRow];
    var at = Math.max(0, Math.min(toIndex, target.length));
    var cap = capacity(grid, toRow);
    var used = target.reduce(function (a, x) { return a + x.span; }, 0);
    var mins = target.reduce(function (a, x) { return a + minOf(x.card); }, 0);
    function attempt(t) {
      var row;
      if (cap - used >= t.span) { row = copyRows([target])[0]; row.splice(at, 0, t); }
      else if (cap - mins >= minOf(t.card)) row = squeezeRow(target, t.card, t.span, at, t.height, cap);
      else return null;
      var next = copyRows(grid);
      next[toRow] = row;
      next = trimRows(next);
      return fits(next) ? next : null;
    }
    var h = Math.max(1, Math.min(tile.height || 1, layoutLimit() - toRow));
    return attempt({ card: tile.card, span: tile.span, height: h }) ||
      (h > 1 ? attempt({ card: tile.card, span: tile.span, height: 1 }) : null);
  }

  function removeCard(rows, r, index) {
    var grid = copyRows(rows);
    grid[r].splice(index, 1);
    return trimRows(grid);
  }

  /**
   * カードを [fromRow] 行の [fromIndex] 番目から [toRow] 行の [toIndex] 番目（抜いたあとの位置）へ動かす（アプリの CardLayout.move と同じ）。
   * 行き先の行のカードを最小の幅まで縮めても入らなければ null。
   */
  function moveCard(rows, fromRow, fromIndex, toRow, toIndex) {
    var tile = copyRows(rows)[fromRow][fromIndex];
    var grid = copyRows(rows);
    grid[fromRow].splice(fromIndex, 1);
    if (toRow === fromRow) {
      grid[toRow].splice(Math.max(0, Math.min(toIndex, grid[toRow].length)), 0, tile);
      grid = trimRows(grid);
      if (fits(grid)) return grid;
      return putAt(removeCard(rows, fromRow, fromIndex), { card: tile.card, span: tile.span, height: 1 }, toRow, toIndex);
    }
    return putAt(grid, tile, toRow, toIndex);
  }

  /** 使っていないカードを足す（元の幅で。足りなければほかを縮める）。 */
  function insertCard(rows, card, toRow, toIndex) {
    return putAt(rows, { card: card, span: defSpan(card), height: 1 }, toRow, toIndex);
  }

  /** カードの表示のチェックボックス（「使っていないカード」はここが外れているもの）。 */
  function cardBox(card) {
    var flag = cardInfo(card).flag;
    return flag ? document.querySelector('input[data-w="' + flag + '"]') : null;
  }
  function unusedCards() {
    return (config.choices.cards || []).filter(function (c) { var box = cardBox(c.id); return box && !box.checked; });
  }

  // 幅・高さを変えている最中（drag）と、カードを動かしている最中（move）
  var drag = null;
  var move = null;
  var ROW_H = 74, ROW_GAP = 8, INSET = 6;

  function cardEl(info, span, height, removing) {
    var card = document.createElement("div");
    card.className = "lay-card";
    var name = document.createElement("div");
    name.className = "lay-name";
    name.textContent = info.label;
    var width = document.createElement("div");
    var min = span <= minOf(info.id);
    width.className = "lay-span" + (removing ? " bad" : min ? " min" : "");
    width.textContent = removing ? L("離すと外します", "Release to remove") : span + L(" 列", " cols") + (height > 1 ? " × " + height + L(" 行", " rows") : "") + (min ? L("（最小）", " (min)") : "");
    card.appendChild(name);
    card.appendChild(width);
    return card;
  }

  function renderLayout() {
    var root = $("layoutEditor");
    var count = Math.max(layoutLimit(), LS[layoutMode].rows.length);
    root.innerHTML = "";
    root.style.height = (count * ROW_H + (count - 1) * ROW_GAP) + "px";
    // 動かしている最中は、元の場所からそのカードを抜いて描く（差し込む位置の線と揃えるため）
    var shown = move && move.started && !move.tray ? removeCard(LS[layoutMode].rows, move.row, move.index) : LS[layoutMode].rows;
    var placed = placedOf(shown);
    for (var r = 0; r < count; r++) {
      var el = document.createElement("div");
      var target = move && move.drop && !move.drop.remove && move.drop.row === r ? move.drop : null;
      el.className = "lay-row" + (target ? " target" : "");
      el.style.top = (r * (ROW_H + ROW_GAP)) + "px";
      el.setAttribute("data-row", r);
      if (target) {
        var mark = document.createElement("div");
        mark.className = "lay-drop" + (target.fits ? "" : " bad");
        mark.style.left = (target.col / COLUMNS * 100) + "%";
        el.appendChild(mark);
      } else {
        // いちばん広い空き（上から伸びてきたカードの下も使っている扱い）に、空いている列の数を出す
        var used = [];
        placed.forEach(function (p) { if (r >= p.row && r < p.row + p.height) for (var c = p.col; c < p.col + p.span; c++) used[c] = true; });
        var best = null, start = -1;
        for (var c = 0; c <= COLUMNS; c++) {
          var free = c < COLUMNS && !used[c];
          if (free && start < 0) start = c;
          if (!free && start >= 0) { if (!best || c - start > best[1]) best = [start, c - start]; start = -1; }
        }
        if (best && best[1] >= 2) {
          var label = document.createElement("div");
          label.className = "lay-free";
          label.style.left = (best[0] / COLUMNS * 100) + "%";
          label.textContent = best[1] === COLUMNS ? L("空いている行", "Empty row") : L("余白 ", "Gap ") + best[1] + L(" 列", " cols");
          el.appendChild(label);
        }
      }
      root.appendChild(el);
    }
    placed.forEach(function (p) {
      var info = cardInfo(p.card);
      var active = drag && drag.row === p.row && drag.index === p.index;
      var card = cardEl(info, p.span, p.height, false);
      if (active) card.className += " active";
      card.style.left = "calc(" + (p.col / COLUMNS * 100) + "% + 3px)";
      card.style.width = "calc(" + (p.span / COLUMNS * 100) + "% - 6px)";
      card.style.top = (p.row * (ROW_H + ROW_GAP) + INSET) + "px";
      card.style.height = (p.height * ROW_H + (p.height - 1) * ROW_GAP - INSET * 2) + "px";
      card.setAttribute("data-row", p.row);
      card.setAttribute("data-index", p.index);
      root.appendChild(card);
      if (move) return;
      // 右の壁のつまみ（幅）と、下の壁のつまみ（高さ）
      var grip = document.createElement("div");
      grip.className = "lay-grip" + (active && drag.axis === "x" ? " active" : "");
      grip.style.left = ((p.col + p.span) / COLUMNS * 100) + "%";
      grip.style.top = card.style.top;
      grip.style.height = card.style.height;
      grip.setAttribute("data-row", p.row);
      grip.setAttribute("data-index", p.index);
      grip.title = L("ドラッグして幅を変える", "Drag to change the width");
      root.appendChild(grip);
      var vgrip = document.createElement("div");
      vgrip.className = "lay-vgrip" + (active && drag.axis === "y" ? " active" : "");
      vgrip.style.left = "calc(" + ((p.col + p.span / 2) / COLUMNS * 100) + "% - 20px)";
      vgrip.style.top = (p.row * (ROW_H + ROW_GAP) + INSET + p.height * ROW_H + (p.height - 1) * ROW_GAP - INSET * 2 - 10) + "px";
      vgrip.setAttribute("data-row", p.row);
      vgrip.setAttribute("data-index", p.index);
      vgrip.title = L("ドラッグして高さを変える", "Drag to change the height");
      root.appendChild(vgrip);
    });

    // 使っていないカード
    var tray = $("layoutTray");
    tray.innerHTML = "";
    var unused = unusedCards();
    $("layoutTrayLabel").textContent = unused.length
      ? L("使っていないカード（掴んで上の枠へ動かすと足せます）", "Unused cards (grab and drag into the frame above to add)")
      : L("使っていないカードはありません", "No unused cards");
    $("layoutTrayLabel").className = "lay-tray-label" + (move && move.drop && move.drop.remove ? " bad" : "");
    unused.forEach(function (c) {
      if (move && move.tray && move.card === c.id && move.started) return;
      var chip = document.createElement("div");
      chip.className = "lay-chip";
      chip.setAttribute("data-card", c.id);
      chip.innerHTML = '<div class="lay-name"></div><div class="lay-span"></div>';
      chip.firstChild.textContent = c.label;
      chip.lastChild.textContent = defSpan(c.id) + L(" 列", " cols");
      tray.appendChild(chip);
    });

    $("layoutTabL").className = "ghost" + (layoutMode === "L" ? " active" : "");
    $("layoutTabP").className = "ghost" + (layoutMode === "P" ? " active" : "");
    $("layoutHint").textContent = layoutMode === "P"
      ? L("縦向きの配置です。行は " + layoutLimit() + " 行まで（足りなければ縦にスクロールします）。幅は画面を " + COLUMNS + " 等分した列の単位、高さは行の単位で変わります。縦向きは画面の幅が狭いので、最小の幅は横向きより広くなります。",
          "Portrait layout. Up to " + layoutLimit() + " rows (the screen scrolls vertically if needed). Widths change in columns (the screen is divided into " + COLUMNS + "); heights in rows. Portrait screens are narrower, so minimum widths are larger than in landscape.")
      : L("行は " + layoutLimit() + " 行で固定です。幅は画面を " + COLUMNS + " 等分した列の単位、高さは行の単位で変わります。",
          "There are always " + layoutLimit() + " rows. Widths change in columns (the screen is divided into " + COLUMNS + "), heights in rows.");
    var custom = LS[layoutMode].saved.length > 0;
    $("layoutAuto").disabled = !custom;
    setStatus("layoutMode", custom ? L("自分で決めた配置です", "Custom layout") : L("いまは自動で並べています（幅や場所を動かすと、自分で決めた配置になります）", "Arranged automatically (moving widths or positions makes it a custom layout)"));
  }

  function commitRows(rows) {
    LS[layoutMode].rows = rows;
    LS[layoutMode].saved = trimRows(copyRows(rows));
    renderLayout();
    updateDirty();
  }

  /** 指やマウスの位置から、離したときにどうなるか（入る行と位置、または枠の外で外す）を決める。 */
  function dropAt(x, y) {
    var rect = $("layoutEditor").getBoundingClientRect();
    if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) {
      return { row: -1, index: 0, col: 0, fits: !move.tray, remove: !move.tray };
    }
    var count = Math.max(layoutLimit(), LS[layoutMode].rows.length);
    var r = Math.max(0, Math.min(count - 1, Math.floor((y - rect.top) / (ROW_H + ROW_GAP))));
    var col = rect.width / COLUMNS;
    var base = move.tray ? LS[layoutMode].rows : removeCard(LS[layoutMode].rows, move.row, move.index);
    var index = 0, mark = 0;
    placedOf(base).forEach(function (p) {
      if (p.row !== r) return;
      if (rect.left + (p.col + p.span / 2) * col < x) { index++; mark = p.col + p.span; }
    });
    var next = move.tray ? insertCard(LS[layoutMode].rows, move.card, r, index) : moveCard(LS[layoutMode].rows, move.row, move.index, r, index);
    return { row: r, index: index, col: mark, fits: next !== null, remove: false };
  }

  // つまみを掴んだら幅・高さを変え、カードを掴んで動かしたら置き場所を変える（描き直してもドラッグが切れないよう、動きは document で受ける）
  function startMove(e, el, source) {
    e.preventDefault();
    var rect = el.getBoundingClientRect();
    move = source;
    move.startX = e.clientX; move.startY = e.clientY;
    move.dx = e.clientX - rect.left; move.dy = e.clientY - rect.top;
    move.width = rect.width; move.height = rect.height;
    move.started = false; move.drop = null; move.ghost = null;
  }
  $("layoutEditor").addEventListener("pointerdown", function (e) {
    var grip = e.target.closest ? e.target.closest(".lay-grip, .lay-vgrip") : null;
    if (grip) {
      e.preventDefault();
      var r = Number(grip.getAttribute("data-row"));
      drag = {
        axis: grip.classList.contains("lay-vgrip") ? "y" : "x",
        row: r,
        index: Number(grip.getAttribute("data-index")),
        x: e.clientX,
        y: e.clientY,
        column: $("layoutEditor").getBoundingClientRect().width / COLUMNS,
        start: copyRows(LS[layoutMode].rows)
      };
      renderLayout();
      return;
    }
    var card = e.target.closest ? e.target.closest(".lay-card") : null;
    if (!card) return;
    var row = Number(card.getAttribute("data-row")), index = Number(card.getAttribute("data-index"));
    startMove(e, card, { tray: false, row: row, index: index, card: LS[layoutMode].rows[row][index].card });
  });
  $("layoutTray").addEventListener("pointerdown", function (e) {
    var chip = e.target.closest ? e.target.closest(".lay-chip") : null;
    if (!chip) return;
    var id = chip.getAttribute("data-card");
    startMove(e, chip, { tray: true, row: -1, index: -1, card: id });
    // 置き場の札は小さいので、持ち上げたら枠の中の元の幅の大きさにする
    move.width = $("layoutEditor").getBoundingClientRect().width / COLUMNS * defSpan(id) - 6;
    move.height = ROW_H - INSET * 2;
    move.dx = Math.min(move.dx, move.width / 2);
  });
  document.addEventListener("pointermove", function (e) {
    if (drag) {
      var next = drag.axis === "x"
        ? resizeIn(drag.start, drag.row, drag.index, Math.round((e.clientX - drag.x) / drag.column))
        : setHeight(drag.start, drag.row, drag.index, (drag.start[drag.row][drag.index].height || 1) + Math.round((e.clientY - drag.y) / (ROW_H + ROW_GAP)));
      if (JSON.stringify(next) === JSON.stringify(LS[layoutMode].rows)) return;
      commitRows(next);
      return;
    }
    if (!move) return;
    // 少し動かしてから持ち上げる（クリックだけで並びが崩れないように）
    if (!move.started) {
      if (Math.abs(e.clientX - move.startX) + Math.abs(e.clientY - move.startY) < 6) return;
      move.started = true;
      var ghost = document.createElement("div");
      ghost.className = "lay-card lay-ghost";
      ghost.style.width = move.width + "px";
      ghost.style.height = move.height + "px";
      document.body.appendChild(ghost);
      move.ghost = ghost;
    }
    var drop = dropAt(e.clientX, e.clientY);
    var info = cardInfo(move.card);
    var span = move.tray ? defSpan(info.id) : LS[layoutMode].rows[move.row][move.index].span;
    var height = move.tray || drop.remove ? 1 : LS[layoutMode].rows[move.row][move.index].height || 1;
    var content = cardEl(info, span, height, drop.remove);
    move.ghost.innerHTML = content.innerHTML;
    move.ghost.className = "lay-card lay-ghost" + (drop.remove ? " removing" : "");
    move.ghost.style.height = (drop.remove || move.tray ? ROW_H - INSET * 2 : move.height) + "px";
    move.ghost.style.left = (e.clientX - move.dx) + "px";
    move.ghost.style.top = (e.clientY - Math.min(move.dy, parseFloat(move.ghost.style.height) - 4)) + "px";
    if (!move.drop || JSON.stringify(drop) !== JSON.stringify(move.drop)) {
      move.drop = drop;
      renderLayout();
    }
  });
  function endDrag() {
    if (drag) {
      drag = null;
      renderLayout();
      return;
    }
    if (!move) return;
    var m = move;
    move = null;
    if (m.ghost) m.ghost.parentNode.removeChild(m.ghost);
    var d = m.drop;
    var info = cardInfo(m.card);
    if (!m.started || !d || d.row < 0 && !d.remove || (!m.tray && d.row === m.row && d.index === m.index)) { renderLayout(); return; }
    if (d.remove) {
      // 枠の外で離したら外す（非表示にする）
      cardBox(m.card).checked = false;
      commitRows(removeCard(LS[layoutMode].rows, m.row, m.index));
      return;
    }
    var next = m.tray ? insertCard(LS[layoutMode].rows, m.card, d.row, d.index) : moveCard(LS[layoutMode].rows, m.row, m.index, d.row, d.index);
    if (!next) {
      renderLayout();
      alert(L("ここには入りません\n\n「", "It doesn't fit here\n\n\"") + info.label + L("」は、行き先の行のカードをいちばん狭い幅まで縮めても入りません（最小の幅 ", "\" doesn't fit in that row even if the cards there are shrunk to their narrowest width (minimum width ") + minOf(info.id) +
        L(" 列）。ほかの行を選ぶか、先に行き先の行のカードを動かしてください。", " cols). Choose another row, or move cards out of that row first."));
      return;
    }
    if (m.tray) cardBox(m.card).checked = true;
    commitRows(next);
  }
  document.addEventListener("pointerup", endDrag);
  document.addEventListener("pointercancel", endDrag);

  function setLayoutMode(mode) {
    if (layoutMode === mode) return;
    layoutMode = mode;
    move = null;
    drag = null;
    renderLayout();
  }
  $("layoutTabL").addEventListener("click", function () { setLayoutMode("L"); });
  $("layoutTabP").addEventListener("click", function () { setLayoutMode("P"); });

  $("layoutAuto").addEventListener("click", function () {
    if (LS[layoutMode].auto) {
      alert(L("自動の並べ方に戻せません\n\n", "Can't go back to automatic arrangement\n\n") + LS[layoutMode].auto);
      return;
    }
    var before = collect().settings.display;
    LS[layoutMode].saved = [];
    checkLayout(before, collect().settings.display).catch(function () {});
  });

  /*
   * カードの表示を切り替えたら、タブレットに配置を合わせ直してもらう（判定はアプリと同じ計算）。
   * 空きが足りなければほかのカードを最小の幅まで縮めて入れる。それでも入らないなら理由を出してチェックを戻す。
   * 確かめられないとき（通信の失敗）は止めず、保存時の検査に任せる。
   */
  (function bindCardChecks() {
    var boxes = document.querySelectorAll("input[data-card]");
    for (var i = 0; i < boxes.length; i++) {
      boxes[i].addEventListener("change", function () {
        var box = this;
        var on = box.checked;
        var after = collect().settings.display;
        box.checked = !on;
        var before = collect().settings.display;
        box.checked = on;
        checkLayout(before, after)
          .then(function (r) {
            if (r.ok) return;
            box.checked = !on;
            updateDirty();
            alert(L("カードを増やせません\n\n", "Can't add the card\n\n") + r.message);
          })
          .catch(function () {});
      });
    }
  })();

  // ---------------------------------------------------------------- 全て保存

  $("saveAll").addEventListener("click", function () {
    if (!isDirty()) return;
    saving = true;
    updateDirty();
    setStatus("saveStatus", L("保存中…", "Saving…"));
    api("/api/settings", { method: "POST", body: JSON.stringify(collect()) })
      .then(function (updated) {
        var langChanged = (updated.display.language || "ja") !== (document.documentElement.lang || "ja");
        config = updated;
        // 言語を変えたら、画面の言葉を切り替えるため読み込み直す（保存は済んでいる）
        if (langChanged) { location.reload(); return; }
        render();
        setStatus("saveStatus", L("保存しました", "Saved"), "ok");
        // 地点を変えたときは、端末が市町村を決め直すまで少し待ってから表示し直す
        setTimeout(loadDisasterArea, 3000);
      })
      .catch(function (e) { setStatus("saveStatus", L("エラー: ", "Error: ") + e.message, "err"); })
      .then(function () { saving = false; updateDirty(); });
  });

  // ---------------------------------------------------------------- 試聴（タブレットから鳴る）

  function bindPreview(buttonId, selectId) {
    $(buttonId).addEventListener("click", function () {
      var volume = Number($("noticeVolume").value) / 100;
      api("/api/sound/preview?tone=" + encodeURIComponent($(selectId).value) + "&volume=" + volume, { method: "POST" })
        .catch(function (e) { setStatus("saveStatus", L("エラー: ", "Error: ") + e.message, "err"); });
    });
  }
  bindPreview("previewDisaster", "disasterTone");
  bindPreview("previewCharging", "chargingTone");
  bindPreview("previewTimer", "timerTone");
  NOTICE_KEYS.forEach(function (k) { bindPreview("preview" + k.charAt(0).toUpperCase() + k.slice(1), k + "Tone"); });

  // ---------------------------------------------------------------- 場所

  $("search").addEventListener("click", function () {
    var q = $("q").value.trim();
    if (!q) return;
    $("results").textContent = L("検索中…", "Searching…");
    api("/api/geocode?q=" + encodeURIComponent(q)).then(function (list) {
      $("results").innerHTML = "";
      if (!list.length) {
        $("results").textContent = L("見つかりませんでした。ローマ字か英語で入力してください（例: Sapporo）", "Not found. Type in English or romaji (e.g. Sapporo)");
        return;
      }
      for (var i = 0; i < list.length; i++) {
        (function (r) {
          var b = document.createElement("button");
          b.type = "button";
          b.textContent = r.name + (r.admin ? " / " + r.admin : "") + (r.country ? " / " + r.country : "");
          b.addEventListener("click", function () {
            pendingLocation = { configured: true, name: r.nameJa || r.name, latitude: r.latitude, longitude: r.longitude, timezone: r.timezone, nameEn: r.nameEn || null };
            $("results").innerHTML = "";
            $("q").value = "";
            renderPlace();
            updateDirty();
          });
          $("results").appendChild(b);
        })(list[i]);
      }
    }).catch(function (e) { $("results").textContent = L("エラー: ", "Error: ") + e.message; });
  });

  // ---------------------------------------------------------------- その場で効く操作

  function renderWallpaper() {
    var on = !!(config.wallpaper && config.wallpaper.imageSetAt > 0);
    $("wallpaperClear").disabled = !on;
    setStatus("wallpaperStatus", on ? L("背景画像を表示中", "Showing a background image") : L("背景画像なし", "No background image"));
    // いまの背景の縮図。画像は設定した時刻を付けて読み、変わったときだけ取り直す。無ければ既定の背景（地の色と上の淡い光）
    var frame = $("wallpaperPreview");
    frame.style.backgroundImage = on ? "url(/api/wallpaper?at=" + config.wallpaper.imageSetAt + ")" : "";
    frame.classList.toggle("default", !on);
  }

  /** 画像はそのまま送り、縮小と向きの補正はタブレット側で行う。 */
  $("wallpaperFile").addEventListener("change", function () {
    var file = this.files && this.files[0];
    var input = this;
    if (!file) return;
    setStatus("wallpaperStatus", L("送信中…", "Sending…"));
    fetch("/api/wallpaper", { method: "POST", cache: "no-store", headers: { "Content-Type": file.type || "application/octet-stream" }, body: file })
      .then(function (res) {
        return res.text().then(function (t) {
          var data = t ? JSON.parse(t) : null;
          if (!res.ok) throw new Error((data && (data.detail || data.error)) || "HTTP " + res.status);
          return data;
        });
      })
      .then(function (updated) {
        config.wallpaper = updated.wallpaper;
        renderWallpaper();
        setStatus("wallpaperStatus", L("背景画像を設定しました", "Background image set"), "ok");
      })
      .catch(function (e) { setStatus("wallpaperStatus", L("エラー: ", "Error: ") + e.message, "err"); })
      .then(function () { input.value = ""; });
  });

  $("wallpaperClear").addEventListener("click", function () {
    setStatus("wallpaperStatus", L("処理中…", "Working…"));
    api("/api/wallpaper/clear", { method: "POST", body: "{}" })
      .then(function (updated) {
        config.wallpaper = updated.wallpaper;
        renderWallpaper();
        setStatus("wallpaperStatus", L("背景画像を外しました", "Background image removed"), "ok");
      })
      .catch(function (e) { setStatus("wallpaperStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  $("spotifyConnect").addEventListener("click", function () { window.location.href = "/api/spotify/start"; });

  $("spotifyDisconnect").addEventListener("click", function () {
    setStatus("spotifyLink", L("解除中…", "Disconnecting…"));
    api("/api/spotify/disconnect", { method: "POST" })
      .then(function (updated) { config.spotify = updated.spotify; renderSpotify(); setStatus("spotifyLink", L("連携を解除しました", "Disconnected"), "ok"); })
      .catch(function (e) { setStatus("spotifyLink", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  $("savePin").addEventListener("click", function () {
    setStatus("lanStatus", L("設定中…", "Setting…"));
    api("/api/lan", { method: "POST", body: JSON.stringify({ pin: $("pin").value }) })
      .then(function (updated) {
        config.lan = updated.lan;
        $("pin").value = "";
        renderLan();
        setStatus("lanStatus", L("PIN を設定しました（既存のログインは無効化されます）", "PIN set (existing sign-ins are revoked)"), "ok");
      })
      .catch(function (e) { setStatus("lanStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  $("lanToggle").addEventListener("click", function () {
    var next = !config.lan.enabled;
    if (next && !confirm(L("LAN 公開を有効にします。信頼できる家庭内 LAN でのみ使用してください。続けますか？", "Enable LAN access? Use it only on a trusted home LAN."))) return;
    api("/api/lan", { method: "POST", body: JSON.stringify({ enabled: next }) })
      .then(function (updated) {
        config.lan = updated.lan;
        renderLan();
        // 待受の張り替え（約 0.3 秒後）が終わってから、待受アドレスを読み直す
        setTimeout(function () { loadDevice().catch(function () {}); }, 1500);
      })
      .catch(function (e) { setStatus("lanStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  $("launcherToggle").addEventListener("click", function () {
    api("/api/device", { method: "POST", body: JSON.stringify({ launcherHomeEnabled: !device.launcherHomeEnabled }) })
      .then(function (updated) { device = updated; renderDevice(); })
      .catch(function (e) { setStatus("launcherStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  $("refreshNow").addEventListener("click", function () {
    setStatus("refreshStatus", L("取得中…", "Fetching…"));
    api("/api/refresh", { method: "POST", body: "{}" })
      .then(function () { setStatus("refreshStatus", L("取得しました", "Fetched"), "ok"); loadDisasterArea(); })
      .catch(function (e) { setStatus("refreshStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  // ---------------------------------------------------------------- 外からの通知

  var notifyInfo = null;

  function renderNotify() {
    var n = notifyInfo;
    if (!n) return;
    $("notifyToggle").textContent = n.enabled ? L("受け付けをやめる", "Stop accepting") : L("外からの通知を受け付ける", "Accept external notices");
    setStatus("notifyStatus", n.enabled ? L("受け付けています", "Accepting") : L("受け付けていません", "Not accepting"), n.enabled ? "ok" : "");
    $("notifyBox").hidden = !n.enabled;
    $("notifyToken").textContent = n.token || "";
    var url = n.lanUrl || "http://" + L("<タブレットの IP>", "<tablet IP>") + ":8080/api/notify";
    $("notifyExample").textContent =
      "curl -X POST " + url + " \\\n" +
      "  -H 'Authorization: Bearer " + (n.token || "") + "' \\\n" +
      "  -H 'Content-Type: application/json' \\\n" +
      "  -d '{\"title\":\"" + L("洗濯", "Laundry") + "\",\"text\":\"" + L("終わりました", "Done") + "\"}'";
    $("notifyLanNote").hidden = n.lanEnabled;
  }

  function loadNotify() {
    return api("/api/notify/config").then(function (n) { notifyInfo = n; renderNotify(); })
      .catch(function (e) { setStatus("notifyStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  }

  function changeNotify(patch) {
    api("/api/notify/config", { method: "POST", body: JSON.stringify(patch) })
      .then(function (n) { notifyInfo = n; renderNotify(); })
      .catch(function (e) { setStatus("notifyStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  }

  $("notifyToggle").addEventListener("click", function () { changeNotify({ enabled: !(notifyInfo && notifyInfo.enabled) }); });
  $("notifyRegenerate").addEventListener("click", function () {
    if (!confirm(L("トークンを作り直します。送る側の設定も直す必要があります。続けますか？", "Regenerate the token? You'll need to update the sender too."))) return;
    changeNotify({ regenerate: true });
  });

  // ---------------------------------------------------------------- バックアップ

  $("backupExport").addEventListener("click", function () {
    // Cookie で認証されるので、そのまま開けばファイルとして保存される
    location.href = "/api/backup";
  });

  function restoreFrom(path, body) {
    setStatus("backupStatus", L("読み込み中…", "Restoring…"));
    return api(path, { method: "POST", body: body })
      .then(function () {
        setStatus("backupStatus", L("読み込みました。画面を読み直します…", "Restored. Reloading…"), "ok");
        setTimeout(function () { location.reload(); }, 800);
      })
      .catch(function (e) { setStatus("backupStatus", L("エラー: ", "Error: ") + e.message, "err"); throw e; });
  }

  $("backupImport").addEventListener("click", function () {
    var file = $("backupFile").files[0];
    if (!file) { setStatus("backupStatus", L("ファイルを選んでください", "Choose a file"), "warn"); return; }
    if (!confirm(L("いまの設定を、このファイルの内容で置き換えます。続けますか？", "Replace the current settings with this file?"))) return;
    file.text().then(function (text) { return restoreFrom("/api/restore", text); }).catch(function () {});
  });

  // ---------------------------------------------------------------- 端末の中の控え

  var BACKUP_KINDS = {
    auto: ["自動", "Auto"],
    manual: ["手動", "Manual"],
    prerestore: ["戻す直前", "Before restore"]
  };

  function pad2(n) { return (n < 10 ? "0" : "") + n; }

  function backupTime(ms) {
    var d = new Date(ms);
    return d.getFullYear() + "/" + pad2(d.getMonth() + 1) + "/" + pad2(d.getDate()) + " " + pad2(d.getHours()) + ":" + pad2(d.getMinutes());
  }

  function renderLocalBackups(list) {
    var box = $("localBackupList");
    box.innerHTML = "";
    if (!list.length) {
      var none = document.createElement("div");
      none.className = "hint";
      none.textContent = L("まだ控えがありません", "No backups yet");
      box.appendChild(none);
      return;
    }
    list.forEach(function (b) {
      var line = document.createElement("div");
      line.className = "row";
      line.style.padding = "6px 0";
      var kind = BACKUP_KINDS[b.kind] || [b.kind, b.kind];
      var label = document.createElement("span");
      label.style.minWidth = "220px";
      label.textContent = backupTime(b.createdAt) + "  " + L(kind[0], kind[1]) + "  " + Math.max(1, Math.round(b.size / 1024)) + " KB";
      var button = document.createElement("button");
      button.type = "button";
      button.className = "ghost";
      button.textContent = L("この控えに戻す", "Restore this");
      button.addEventListener("click", function () {
        if (!confirm(L("いまの設定を、" + backupTime(b.createdAt) + " の控えで置き換えます（戻す前のいまの設定も控えます）。続けますか？", "Replace the current settings with the backup from " + backupTime(b.createdAt) + "? (The current settings are backed up first.)"))) return;
        setStatus("localBackupStatus", L("戻しています…", "Restoring…"));
        api("/api/restore/backup?name=" + encodeURIComponent(b.name), { method: "POST", body: "{}" })
          .then(function () {
            setStatus("localBackupStatus", L("戻しました。画面を読み直します…", "Restored. Reloading…"), "ok");
            setTimeout(function () { location.reload(); }, 800);
          })
          .catch(function (e) { setStatus("localBackupStatus", L("エラー: ", "Error: ") + e.message, "err"); });
      });
      line.appendChild(label);
      line.appendChild(button);
      box.appendChild(line);
    });
  }

  function loadLocalBackups() {
    return api("/api/status").then(function (st) { renderLocalBackups(st.backups || []); })
      .catch(function (e) { setStatus("localBackupStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  }

  $("backupNow").addEventListener("click", function () {
    setStatus("localBackupStatus", L("控えています…", "Saving…"));
    api("/api/backups", { method: "POST", body: "{}" })
      .then(function () { setStatus("localBackupStatus", L("控えました", "Saved"), "ok"); return loadLocalBackups(); })
      .catch(function (e) { setStatus("localBackupStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  });

  // ---------------------------------------------------------------- 取得状況

  function ago(ms) {
    if (!ms) return L("まだ取りに行っていません", "Not fetched yet");
    var s = Math.max(0, Math.round((Date.now() - ms) / 1000));
    if (s < 60) return L(s + " 秒前", s + " s ago");
    if (s < 3600) return L(Math.round(s / 60) + " 分前", Math.round(s / 60) + " min ago");
    if (s < 86400) return L(Math.round(s / 3600) + " 時間前", Math.round(s / 3600) + " h ago");
    return L(Math.round(s / 86400) + " 日前", Math.round(s / 86400) + " d ago");
  }

  function row(label, value, kind) {
    var line = document.createElement("div");
    line.className = "row";
    line.style.padding = "6px 0";
    var name = document.createElement("span");
    name.style.minWidth = "140px";
    name.textContent = label;
    var text = document.createElement("span");
    text.className = "status" + (kind ? " " + kind : "");
    text.textContent = value;
    line.appendChild(name);
    line.appendChild(text);
    return line;
  }

  function loadStatus() {
    setStatus("statusStatus", L("読み込み中…", "Loading…"));
    return api("/api/status").then(function (st) {
      var list = $("statusList");
      list.innerHTML = "";
      (st.sources || []).forEach(function (src) {
        if (!src.enabled) list.appendChild(row(src.name, L("使っていません", "Not in use")));
        else if (src.lastError) list.appendChild(row(src.name, ago(src.fetchedAt) + L(" — エラー: ", " — error: ") + src.lastError, "err"));
        else list.appendChild(row(src.name, ago(src.fetchedAt), src.fetchedAt ? "ok" : "warn"));
      });
      var bad = st.quarantined || [];
      $("quarantineBox").hidden = bad.length === 0;
      var q = $("quarantineList");
      q.innerHTML = "";
      bad.forEach(function (name) {
        var line = document.createElement("div");
        line.className = "row";
        line.style.padding = "6px 0";
        var label = document.createElement("code");
        label.textContent = name;
        var button = document.createElement("button");
        button.type = "button";
        button.className = "ghost";
        button.textContent = L("この設定に戻す", "Restore this");
        button.addEventListener("click", function () {
          if (!confirm(L("いまの設定を、" + name + " の内容で置き換えます。続けますか？", "Replace the current settings with " + name + "?"))) return;
          restoreFrom("/api/restore/quarantined?name=" + encodeURIComponent(name), "{}").catch(function () {});
        });
        line.appendChild(label);
        line.appendChild(button);
        q.appendChild(line);
      });
      setStatus("statusStatus", "");
    }).catch(function (e) { setStatus("statusStatus", L("エラー: ", "Error: ") + e.message, "err"); });
  }

  $("statusReload").addEventListener("click", loadStatus);

  // ---------------------------------------------------------------- 起動

  showPane(location.hash.replace("#", "") || "general");

  api("/api/settings")
    .then(function (c) {
      config = c;
      render();
      return Promise.all([loadDevice(), loadDisasterArea(), loadRailways().catch(function () {})]);
    })
    .catch(function (e) { $("access").textContent = L("読み込みエラー: ", "Load error: ") + e.message; });
})();
