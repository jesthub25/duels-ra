// RoseAC hile kontrolu + HubThat baglantisi: gercek eklentilerle. Sonda cokme onarimi denenir.
'use strict';
const fs = require('fs');
const path = require('path');
const {
  SERVER_DIR, consoleLines, log, sleep, check, startServer, stopServer, crashServer, waitConsole, cmd, cmdExpect, test,
  makeBot, waitChat, waitWindow, openWindow, useNpc, inArena, hasStrength, click, until, run,
} = require('./lib');

const plugins = path.join(SERVER_DIR, 'plugins');
const states = () => fs.readdirSync(path.join(plugins, 'DuelSira/states')).length;
const near = (b, x, z) => Math.hypot(b.entity.position.x - x, b.entity.position.z - z) < 2;
const SPAWN = [45.5, 25.5];
const ROOM = [50.5, -25.5];

async function main() {
  fs.mkdirSync(path.join(plugins, 'RoseAC'), { recursive: true });
  // Botlarin fizigi kapali: RoseAC yalnizca bildirsin
  fs.writeFileSync(path.join(plugins, 'RoseAC/config.yml'), 'koruma-duzeyi: orta\nsadece-bildirim: true\n');
  fs.mkdirSync(path.join(plugins, 'HubThat'), { recursive: true });
  fs.writeFileSync(path.join(plugins, 'HubThat/config.yml'), 'update-checker:\n  enable: false\ngamemode:\n  set-on-join: false\nteleportation:\n  teleport-to-hub-on-join: false\n  teleport-to-hub-on-respawn: false\n  respawn-handler: false\n');

  check(await startServer(), 'Sunucu acildi');
  check(consoleLines.some((l) => /RoseAC etkin/.test(l)), 'RoseAC etkin');
  cmd('rg flag -w world __global__ pvp deny');

  const S = await makeBot('Yetkili');
  let A = await makeBot('BotA');
  let B = await makeBot('BotB');
  const C = await makeBot('BotC');
  cmd('op Yetkili');
  await sleep(1500);
  const goto = async (b, x, z, yaw = 0) => { cmd(`tp ${b.username} ${x} -60 ${z} ${yaw} 0`); await until(() => near(b, x, z)); await sleep(700); };
  const say = async (b, chat, re, name, who = b) => { const w = waitChat(who, re); b.chat(chat); check(await w, name); };

  // --- Kurulum
  await goto(S, ...ROOM);
  await say(S, '/kontrolalani oyuncu', /yetkilinin duracağı/, 'Kontrol alani: oyuncu');
  await goto(S, 55.5, -25.5);
  await say(S, '/kontrolalani yetkili', /yetkilinin yeri ayarlandı/, 'Kontrol alani: yetkili');
  await goto(S, ...SPAWN);
  await say(S, '/setspawn', /successfully set the spawn/, 'HubThat spawn ayarlandi');
  await goto(S, 110, 110);
  await say(S, '//pos1 100,-61,100', /position set/i, 'pos1');
  await say(S, '//pos2 120,-50,120', /position set/i, 'pos2');
  await say(S, '/duel olustur test1', /oluşturuldu/, 'Arena');
  await goto(S, 109.5, 110.5, -90);
  await say(S, '/duel arena test1 setspawn1', /spawn 1/, 'spawn1');
  await goto(S, 111.5, 110.5, 90);
  await say(S, '/duel arena test1 setspawn2', /spawn 2/, 'spawn2');
  cmd('give Yetkili minecraft:iron_sword 1');
  await sleep(700);
  await say(S, '/duel kit olustur kit1', /oluşturuldu/, 'Kit');
  await goto(S, 0.5, 0.5, -90);
  await say(S, '/duelsira ekle villager', /NPC'si oluşturuldu/, 'NPC');
  await goto(S, 5.5, 5.5);
  const home = async () => {
    cmd('tp BotA 2 -60 2'); cmd('tp BotB 2 -60 -1'); cmd('tp BotC -1 -60 2');
    await sleep(2200);
  };
  await home();
  const clean = async (b) => {
    const w = waitChat(b, /temizsin/);
    S.chat('/temiz ' + b.username);
    check(await w && await until(() => near(b, ...SPAWN)), b.username + ' temiz cikti, HubThat spawninda');
    await sleep(800);
  };

  // --- 1) Sirada bekleyen kontrole cekilir
  await sleep(500);
  let w = waitChat(A, /Duel sırasına girdin/);
  useNpc(A);
  check(await w, 'A sirada');
  w = waitChat(A, /Hile kontrolü başladığı için duel sırasından çıkarıldın/);
  S.chat('/kontrol BotA');
  check(await w, 'Siradaki oyuncu kontrole cekilince siradan cikti');
  check(consoleLines.some((l) => /RoseAC .* hile kontrolune baglanildi/.test(l)), 'RoseAC baglantisi kuruldu');
  check(await until(() => near(A, ...ROOM)), 'A kontrol alaninda');
  w = waitChat(B, /Duel sırasına girdin/);
  useNpc(B);
  check(await w, 'B siraya girdi');
  check(!(await waitChat(B, /eşleştin/, 3000)), 'Kontroldeki oyuncuyla eslesme olmadi');
  await say(B, '/duel BotA', /BotA şu an hile kontrolünde/, 'Kontroldeki oyuncuya duel atilamiyor');
  await clean(A);

  // --- 2) Eslesme sorusu acikken kontrole cekilir (B hala sirada)
  await home();
  let m = waitChat(B, /BotA oyuncusuyla eşleştin/);
  useNpc(A);
  check(await m, 'A-B eslesti');
  w = waitChat(A, /duel sırasından çıkarıldın/);
  m = waitChat(B, /Tekrar duel sırasının başına/);
  S.chat('/kontrol BotA');
  check(await w, 'Eslesmedeki oyuncu kontrole alininca cikarildi');
  check(await m, 'Rakibi siranin basina dondu');
  await clean(A);

  // --- 3) Sira duellosunda kontrole cekilir (B sirada, C girer)
  await home();
  cmd('clear BotB'); cmd('clear BotC');
  cmd('give BotC minecraft:diamond 5');
  await sleep(800);
  m = waitChat(B, /BotC oyuncusuyla eşleştin/);
  useNpc(C);
  check(await m, 'B-C eslesti');
  w = waitChat(B, /Duel başlıyor/);
  B.chat('/duelsira evet');
  await sleep(300);
  C.chat('/duelsira evet');
  check(await w, 'Sira duellosu basladi');
  await sleep(4800); // geri sayim 3 sn
  check(inArena(B) && inArena(C) && await hasStrength('BotB'), 'Ikisi de arenada, Kuvvet I var');

  // Anticheat'in iptal ettigi vurus duelde geri acilmamali
  const hit = async () => { const hp = C.health; B.attack(B.players.BotC.entity); await sleep(1200); return hp - C.health; };
  check(await hit() > 0, 'Normal vurus isliyor (WorldGuard pvp deny olsa da)');
  await say(S, '/roseac dondur BotB', /BotB/, 'B donduruldu');
  check(await hit() <= 0, 'RoseAC iptal ettigi vurus duelde de islemiyor');
  S.chat('/roseac dondur BotB');
  await sleep(800);
  cmd('setblock 115 -60 115 minecraft:gold_block');

  w = waitChat(C, /Hile kontrolü başladığı için duelin sonlandırıldı/);
  m = waitChat(B, /BotC hile kontrolüne alındı, duel kazanansız bitti/);
  const reset = waitConsole(/Arena 'test1': \d+ blok geri yuklendi/, 20000);
  S.chat('/kontrol BotC');
  check(await w, 'Duellodaki oyuncu kontrole cekilince duel bitti');
  check(await m, 'Rakibine haber verildi');
  check(await until(() => near(B, ...SPAWN)), 'Rakibi HubThat spawnina gonderildi');
  check(await until(() => near(C, ...ROOM)), 'Kontrol edilen kontrol alaninda');
  check(await reset && await test('if block 115 -60 115 minecraft:air'), 'Arena geri yuklendi');
  check(!(await hasStrength('BotB')) && !(await hasStrength('BotC')), 'Kuvvet I ikisinden de alindi');
  await sleep(2500);
  check(near(C, ...ROOM) && near(B, ...SPAWN), 'Kimse geri cekilmedi');
  check(C.inventory.count(C.registry.itemsByName.diamond.id) === 5, 'Kontrol edilenin esyalari duruyor');

  // --- 4) Kontrol iptal: RoseAC eski yerine (arenaya) yollar, biz spawna ceviririz
  w = waitChat(C, /iptal/i);
  S.chat('/kontrol iptal BotC');
  check(await w, 'Kontrol iptal edildi');
  await sleep(2000);
  check(!inArena(C) && near(C, ...SPAWN), 'Iptalde arenaya degil spawna dondu');

  // --- 5) Kitli duelde kontrole cekilir
  const kitDuel = async () => {
    await home();
    cmd('clear BotA'); cmd('clear BotB');
    cmd('give BotA minecraft:apple 2'); cmd('give BotB minecraft:gold_ingot 3');
    await sleep(1000);
    let win = await openWindow(A, '/duel BotB');
    check(win, 'Duel menusu');
    let next = waitWindow(A);
    await click(A, 13);
    await next;
    next = waitWindow(A);
    await click(A, 1);
    await next;
    const req = waitChat(B, /duel teklifi gönderdi/);
    await click(A, 0);
    check(await req, 'Kitli istek gitti');
    const st = waitChat(B, /Duel başlıyor/);
    B.chat('/duel kabul BotA');
    check(await st, 'Kitli duel basladi');
    await sleep(4800);
  };
  const count = (b, item) => b.inventory.count(b.registry.itemsByName[item].id);
  const own = () => count(A, 'apple') === 2 && count(A, 'iron_sword') === 0 && count(B, 'gold_ingot') === 3 && count(B, 'iron_sword') === 0;
  await kitDuel();
  check(count(A, 'iron_sword') === 1 && count(A, 'apple') === 0, 'Kit verildi');
  B.tossStack(B.inventory.items().find((i) => i.name === 'iron_sword')).catch(() => {});
  await sleep(800);
  w = waitChat(B, /BotA hile kontrolüne alındı/);
  S.chat('/kontrol BotA');
  check(await w && await until(() => near(B, ...SPAWN)), 'Kitli duel bitti, rakip spawnda');
  check(await until(own, 4000), 'Kontroldekinin ve rakibinin kendi envanteri geri geldi, kit kalmadi');
  check(states() === 0, 'Envanter yedekleri temizlendi');
  await sleep(1500);
  check(!(await test('if entity @e[type=minecraft:item,nbt={Item:{id:"minecraft:iron_sword"}}]')), 'Yere atilan kit esyasi silindi');
  await clean(A);
  check(own(), 'Kontrol sonrasi envanter duruyor');

  // --- 6) Kitli duelde sunucu coker
  await kitDuel();
  cmd('setblock 115 -60 115 minecraft:gold_block');
  cmd('save-all flush');
  await waitConsole(/Saved the game/, 20000);
  check(states() === 2, 'Yedekler diskte');
  check(await crashServer(), 'Sunucu coktu');
  [S, A, B, C].forEach((b) => b.end());
  await sleep(1000);
  const repaired = waitConsole(/Arena 'test1': [1-9]\d* blok geri yuklendi/, 320000);
  check(await startServer(), 'Sunucu yeniden acildi');
  check(await repaired && await test('if block 115 -60 115 minecraft:air'), 'Kirli kalan arena acilista onarildi');
  A = await makeBot('BotA');
  B = await makeBot('BotB');
  check(await until(own, 10000), 'Cokme sonrasi giriste kendi envanterleri geri geldi');
  await sleep(1000);
  check(!inArena(A) && !inArena(B), 'Giriste arenadan cikarildilar');
  check(states() === 0, 'Yedekler kullanilip silindi');

  // --- 7) Duel surerken duzgun kapanis
  await kitDuel();
  cmd('setblock 115 -60 115 minecraft:gold_block');
  await sleep(500);
  check(await stopServer(), 'Sunucu duel ortasinda duzgun kapandi');
  check(states() === 0 && !fs.existsSync(path.join(plugins, 'DuelSira/arenas/test1.dirty')), 'Kapanista envanterler verildi, arena sifirlandi');
  await sleep(1000);
  check(await startServer(), 'Sunucu acildi');
  check(await cmdExpect('forceload add 100 100 120 120', /force loaded/), 'Arena yuklendi');
  await sleep(1500);
  check(await test('if block 115 -60 115 minecraft:air'), 'Kapanista geri yuklenen arena kaydedilmis');
  A = await makeBot('BotA');
  check(await until(() => count(A, 'apple') === 2 && count(A, 'iron_sword') === 0) && !inArena(A), 'Oyuncu kendi envanteriyle, arena disinda');
  A.quit();
  await sleep(1000);
  check(await stopServer(), 'Sunucu kapandi');
}

run(main);
