#!/usr/bin/env node
// APK の署名（Ed25519）。FlareStackIDE の tools/manifest.swift と同じ形式:
//   署名ファイル = 「ファイルの中身そのものへの 64 バイトの署名」を Base64 にした 1 行（<ファイル名>.sig）
//   鍵ファイル   = 「生の 32 バイトの秘密鍵」を Base64 にしたもの（権限 0600）
//
//   node tools/sign-apk.mjs --keygen               鍵を作り、公開鍵（Base64）を表示する
//   node tools/sign-apk.mjs --sign <apk>           <apk>.sig を書く（鍵が無ければ警告して何もしない）
//   node tools/sign-apk.mjs --verify <apk> [公開鍵]  署名を確かめる（公開鍵を省くと app の ApkSignature.kt から読む）
//   node tools/sign-apk.mjs --pubkey               いまの鍵の公開鍵を表示する
//
// 鍵の置き場は ~/.dashboard/apk-signing.key（環境変数 DASHBOARD_SIGNING_KEY で変えられる）。リポジトリには入れない。
// 署名するのは APK だけ。カードや設定には署名しない。
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const keyPath = process.env.DASHBOARD_SIGNING_KEY || path.join(os.homedir(), ".dashboard", "apk-signing.key");
// PKCS#8 の Ed25519 の前置き（生の 32 バイトの鍵を crypto が読める形に包む）
const PKCS8_PREFIX = Buffer.from("302e020100300506032b657004220420", "hex");
const SPKI_PREFIX = Buffer.from("302a300506032b6570032100", "hex");

const fail = (m) => { console.error(`sign-apk: ${m}`); process.exit(1); };
const warn = (m) => console.error(`sign-apk: ${m}`);

function loadPrivate() {
  let text;
  try { text = fs.readFileSync(keyPath, "utf8").trim(); } catch { return null; }
  const raw = Buffer.from(text, "base64");
  if (raw.length !== 32) fail(`${keyPath} の中身が生の 32 バイトの Base64 ではありません`);
  return crypto.createPrivateKey({ key: Buffer.concat([PKCS8_PREFIX, raw]), format: "der", type: "pkcs8" });
}

function publicRaw(privateKey) {
  const der = crypto.createPublicKey(privateKey).export({ format: "der", type: "spki" });
  return der.subarray(der.length - 32);
}

function publicFrom(b64) {
  const raw = Buffer.from(b64.trim(), "base64");
  if (raw.length !== 32) fail("公開鍵は Base64 の 32 バイトです");
  return crypto.createPublicKey({ key: Buffer.concat([SPKI_PREFIX, raw]), format: "der", type: "spki" });
}

/** app の ApkSignature.kt に書いた公開鍵。 */
function embeddedPublicKey() {
  const here = path.dirname(fileURLToPath(import.meta.url));
  const src = fs.readFileSync(path.join(here, "..", "app/src/main/kotlin/app/dashboard/data/ApkSignature.kt"), "utf8");
  const m = src.match(/PUBLIC_KEY_B64\s*=\s*"([A-Za-z0-9+/=]+)"/);
  if (!m) fail("ApkSignature.kt に PUBLIC_KEY_B64 が見つかりません");
  return m[1];
}

const [cmd, arg, arg2] = process.argv.slice(2);

if (cmd === "--keygen") {
  if (fs.existsSync(keyPath)) fail(`${keyPath} は既にあります（作り直すと、いまの版からは更新できなくなります）`);
  const { privateKey } = crypto.generateKeyPairSync("ed25519");
  const raw = privateKey.export({ format: "der", type: "pkcs8" }).subarray(-32);
  fs.mkdirSync(path.dirname(keyPath), { recursive: true, mode: 0o700 });
  fs.writeFileSync(keyPath, raw.toString("base64"), { mode: 0o600 });
  console.log(publicRaw(privateKey).toString("base64"));
} else if (cmd === "--pubkey") {
  const key = loadPrivate();
  if (!key) fail(`${keyPath} がありません（--keygen で作ります）`);
  console.log(publicRaw(key).toString("base64"));
} else if (cmd === "--sign") {
  if (!arg) fail("使い方: node tools/sign-apk.mjs --sign <apk>");
  const key = loadPrivate();
  if (!key) { warn(`署名鍵 ${keyPath} がないため ${arg} に署名しません`); process.exit(0); }
  const sig = crypto.sign(null, fs.readFileSync(arg), key);
  fs.writeFileSync(`${arg}.sig`, sig.toString("base64"));
  console.log(`署名: ${arg}.sig`);
} else if (cmd === "--verify") {
  if (!arg) fail("使い方: node tools/sign-apk.mjs --verify <apk> [公開鍵]");
  let sigText;
  try { sigText = fs.readFileSync(`${arg}.sig`, "utf8").trim(); } catch { fail(`${arg}.sig がありません`); }
  const sig = Buffer.from(sigText, "base64");
  const ok = sig.length === 64 && crypto.verify(null, fs.readFileSync(arg), publicFrom(arg2 || embeddedPublicKey()), sig);
  if (!ok) fail(`${arg} の署名が合いません`);
  console.log(`署名を確認: ${arg}`);
} else {
  fail("使い方: --keygen | --pubkey | --sign <apk> | --verify <apk> [公開鍵]");
}
