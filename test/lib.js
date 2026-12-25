// Test ortagi: sunucuyu acar/kapatir, mineflayer botlarini baglar
'use strict';
const { spawn } = require('child_process');
const path = require('path');
const mineflayer = require('mineflayer');

const SERVER_DIR = path.join(__dirname, '..', 'server');
const results = [];
const log = (...a) => console.log('[TEST]', ...a);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function check(cond, name) {
  results.push({ name, ok: !!cond });
  log(cond ? 'PASS' : 'FAIL', name);
}

// ------------------------------------------------------------------ sunucu
let srv = null;
const consoleLines = [];
const consoleWaiters = [];
function onServerData(d) {
  for (const raw of d.toString('utf8').split('\n')) {
    const line = raw.replace(/\x1b\[[0-9;]*m/g, '').trimEnd();
    if (!line) continue;
    process.stdout.write('[SRV] ' + line + '\n');
    consoleLines.push(line);
    for (const w of [...consoleWaiters]) {
      if (w.re.test(line)) {
        consoleWaiters.splice(consoleWaiters.indexOf(w), 1);
        w.resolve(line);
      }
    }
  }
}
function waitConsole(re, ms = 15000) {
  return new Promise((resolve) => {
    const w = { re, resolve };
    consoleWaiters.push(w);
    setTimeout(() => {
      const i = consoleWaiters.indexOf(w);
      if (i >= 0) { consoleWaiters.splice(i, 1); resolve(null); }
    }, ms);
  });
}
async function startServer() {
  srv = spawn('java', ['-Xms1G', '-Xmx2G', '-Dfile.encoding=UTF-8', '-jar', 'paper.jar', '--nogui'], { cwd: SERVER_DIR });
  srv.stdout.on('data', onServerData);
  srv.stderr.on('data', onServerData);
  srv.on('exit', () => { srv = null; });
  return waitConsole(/Done \(/, 300000);
}
async function gone(seconds = 60) {
  for (let i = 0; i < seconds * 4 && srv; i++) await sleep(250);
  return !srv;
}
async function stopServer() { cmd('stop'); return gone(); }
/** Cokme taklidi. */
async function crashServer() { srv.kill('SIGKILL'); return gone(); }
function cmd(c) { log('console>', c); srv.stdin.write(c + '\n'); }
async function cmdExpect(c, re, ms = 10000) { const p = waitConsole(re, ms); cmd(c); return p; }
async function test(c) {
  const r = await cmdExpect('execute ' + c, /Test (passed|failed)/);
  return !!(r && /passed/.test(r));
}

// ------------------------------------------------------------------ botlar
function makeBot(name) {
  return new Promise((resolve, reject) => {
    const b = mineflayer.createBot({ host: '127.0.0.1', port: 25565, username: name, version: '1.20.1', auth: 'offline' });
    b.waiters = [];
    b.on('messagestr', (m, pos) => {
      if (pos === 'game_info') return; // action bar
      console.log(`[${name}] ${m}`);
      for (const w of [...b.waiters]) {
        if (w.re.test(m)) { b.waiters.splice(b.waiters.indexOf(w), 1); w.resolve(m); }
      }
    });
    b.on('kicked', (r) => console.log(`[${name}] KICKED`, r));
    b.on('error', (e) => console.log(`[${name}] ERROR`, e && e.message));
    b.once('spawn', () => {
      // Botlar yerinde dursun: fizik kapali (geri itme/isinlanma sonrasi gecersiz paket gondermesinler)
      b.physicsEnabled = false;
      resolve(b);
    });
    setTimeout(() => reject(new Error(name + ' baglanamadi')), 60000);
  });
}
function waitChat(b, re, ms = 8000) {
  return new Promise((resolve) => {
    const w = { re, resolve };
    b.waiters.push(w);
    setTimeout(() => {
      const i = b.waiters.indexOf(w);
      if (i >= 0) { b.waiters.splice(i, 1); resolve(null); }
    }, ms);
  });
}
function waitWindow(b, ms = 5000) {
  return new Promise((resolve) => {
    const h = (w) => resolve(w);
    b.once('windowOpen', h);
    setTimeout(() => { b.removeListener('windowOpen', h); resolve(null); }, ms);
  });
}
async function openWindow(b, chat, ms) { const w = waitWindow(b, ms); b.chat(chat); return w; }
const npcOf = (b) => b.nearestEntity((e) => e.name === 'villager');
function useNpc(b) {
  const e = npcOf(b);
  if (!e) { log('NPC bulunamadi (' + b.username + ')'); return false; }
  b.activateEntity(e);
  return true;
}
const inArena = (b) => {
  const p = b.entity.position;
  return p.x >= 100 && p.x < 121 && p.z >= 100 && p.z < 121;
};
const hasStrength = (name) => test(`if entity @a[name=${name},nbt={ActiveEffects:[{Id:5}]}]`);
async function click(b, slot, mode = 0) {
  try { await b.clickWindow(slot, 0, mode); } catch (e) { /* iptal edilen tiklama */ }
}

/** Bir ornegi beklenen duruma gelene kadar yoklar. */
async function until(fn, ms = 8000) {
  for (let t = 0; t < ms; t += 200) {
    if (await fn()) return true;
    await sleep(200);
  }
  return !!(await fn());
}

/** Konsolda DuelSira hatasi ara, ozeti yaz ve cik. */
function report() {
  const errs = consoleLines.filter((l) => /(ERROR|SEVERE|Exception|Could not pass event)/.test(l) && /duelsira/i.test(l));
  errs.forEach((l) => log('HATA SATIRI:', l));
  check(errs.length === 0, 'Konsolda DuelSira hatasi yok');
  const failed = results.filter((x) => !x.ok);
  log('====================================');
  log(`SONUC: ${results.length - failed.length}/${results.length} basarili`);
  failed.forEach((f) => log('BASARISIZ:', f.name));
  process.exit(failed.length === 0 ? 0 : 1);
}
function run(main) {
  main().then(report).catch((e) => {
    console.error(e);
    if (srv) srv.kill('SIGKILL');
    process.exit(2);
  });
}

module.exports = {
  SERVER_DIR, consoleLines, log, sleep, check, startServer, stopServer, crashServer, waitConsole, cmd, cmdExpect, test,
  makeBot, waitChat, waitWindow, openWindow, npcOf, useNpc, inArena, hasStrength, click, until, run,
};
