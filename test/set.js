// 1) v1.4.0'dan guncelleme: klasordeki hicbir sey kaybolmamali. 2) Set ile eslesme ve yasakli esya.
'use strict';
const fs = require('fs');
const path = require('path');
const { Vec3 } = require('vec3');
const {
  SERVER_DIR, consoleLines, log, sleep, check, startServer, stopServer, cmd, cmdExpect, waitConsole, test,
  makeBot, waitChat, waitWindow, openWindow, useNpc, inArena, click, until, run,
} = require('./lib');

const data = path.join(SERVER_DIR, 'plugins/DuelSira');
const read = (f) => fs.readFileSync(path.join(data, f), 'utf8');
const near = (b, x, z) => Math.hypot(b.entity.position.x - x, b.entity.position.z - z) < 2;

const NAMES = { head: 'Kaskı', chest: 'Göğüslüğü', legs: 'Pantolonu', feet: 'Botu' };
const TYPES = { head: 'helmet', chest: 'chestplate', legs: 'leggings', feet: 'boots' };
/** Renkli adli, lore'lu, buyulu zirh. */
function armor(set, slot, level = 4) {
  const color = set === 'Odin' ? 'gold' : 'aqua';
  const mat = set === 'Odin' ? 'netherite' : 'diamond';
  return `minecraft:${mat}_${TYPES[slot]}{display:{Name:'{"text":"${set} ${NAMES[slot]}","color":"${color}","italic":false}',Lore:['{"text":"Seviye ${level}"}']},Enchantments:[{id:"minecraft:protection",lvl:${level}s}]}`;
}
function wear(name, gear) {
  cmd(`clear ${name}`);
  for (const slot of Object.keys(TYPES)) {
    if (gear[slot]) cmd(`item replace entity ${name} armor.${slot} with ${armor(gear[slot], slot, 1)}`);
  }
}

async function main() {
  const cfg = path.join(data, 'config.yml');
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace('response-time: 5', 'response-time: 10'));

  // ================================================================ Guncelleme
  const current = path.join(SERVER_DIR, 'plugins/DuelSira.jar');
  const fresh = fs.readFileSync(current);
  fs.copyFileSync(process.env.OLD_JAR, current);
  check(await startServer() && consoleLines.some((l) => /DuelSira v1\.4\.0 aktif/.test(l)), 'Eski surum (v1.4.0) acildi');
  cmd('rg flag -w world __global__ pvp deny');
  let S = await makeBot('Yetkili');
  cmd('op Yetkili');
  await sleep(1500);
  const say = async (b, chat, re, name, who = b) => { const w = waitChat(who, re); b.chat(chat); check(await w, name); };
  const goto = async (b, x, z, yaw = 0) => { cmd(`tp ${b.username} ${x} -60 ${z} ${yaw} 0`); await until(() => near(b, x, z)); await sleep(700); };
  await goto(S, 110, 110);
  await say(S, '//pos1 100,-61,100', /position set/i, 'pos1');
  await say(S, '//pos2 120,-50,120', /position set/i, 'pos2');
  await say(S, '/duel olustur test1', /oluşturuldu/, 'Arena (eski surumde)');
  await goto(S, 109.5, 110.5, -90);
  await say(S, '/duel arena test1 setspawn1', /spawn 1/, 'spawn1');
  await goto(S, 111.5, 110.5, 90);
  await say(S, '/duel arena test1 setspawn2', /spawn 2/, 'spawn2');
  await say(S, '/duel kit olustur kit1', /oluşturuldu/, 'Kit');
  await goto(S, 0.5, 0.5, -90);
  await say(S, '/duelsira ekle villager', /NPC'si oluşturuldu/, 'NPC');
  await goto(S, 30.5, 30.5);
  await say(S, '/duel setlobby', /Lobi konumu/, 'Lobi');
  await say(S, '/duelsira kuvvet kapat', /Kapalı/, 'Kuvvet I kapatildi');
  await say(S, '/duelsira set ekle &cEski', /Set oluşturuldu/, 'Eski surumde set eklendi');
  await sleep(500);
  S.quit();
  await sleep(1000);
  check(await stopServer(), 'Eski surum kapandi');
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace(/queue-left: .*/, 'queue-left: "&eOZEL CIKIS YAZISI"'));
  const schem = fs.readFileSync(path.join(data, 'arenas/test1.schem'));
  const kits = read('duelkits.yml');
  const sets = read('setler.yml');

  fs.writeFileSync(current, fresh); // yalnizca jar degisti
  const from = consoleLines.length;
  check(await startServer(), 'Yeni surum eski klasorle acildi');
  const since = (re) => consoleLines.slice(from).some((l) => re.test(l));
  check(since(/DuelSira v1\.5\.0 aktif/) && since(/1 duel sirasi seti yuklendi/) && since(/1 arena yuklendi/) && since(/1 kit yuklendi/) && since(/1 duel sirasi NPC'si yuklendi/), 'Arena, kit, set ve NPC duruyor');
  const now = fs.readFileSync(cfg, 'utf8');
  check(/OZEL CIKIS YAZISI/.test(now) && /strength: false/.test(now) && /^lobby:/m.test(now) && /response-time: 10/.test(now), 'config.yml ayarlari ve yazilar korunmus');
  check(/solid: true/.test(now) && /queue-group-joined:/.test(now), 'Yeni ayarlar ayni dosyaya eklendi');
  check(schem.equals(fs.readFileSync(path.join(data, 'arenas/test1.schem'))) && kits === read('duelkits.yml') && sets === read('setler.yml'), 'Arena yedegi, kitler ve setler degismedi');

  // ================================================================ Setler
  S = await makeBot('Yetkili');
  const A = await makeBot('BotA');
  const B = await makeBot('BotB');
  const C = await makeBot('BotC');
  const D = await makeBot('BotD');
  const E = await makeBot('BotE');
  const all = { BotA: [2, 2], BotB: [2, -1], BotC: [-1, 2], BotD: [-1, -1], BotE: [1, 2] };
  await goto(S, 5.5, 5.5);
  const home = async () => {
    for (const [n, [x, z]] of Object.entries(all)) cmd(`tp ${n} ${x} -60 ${z}`);
    await sleep(2000);
  };
  const join = async (b, re, name) => { const w = waitChat(b, re); useNpc(b); check(await w, name); };
  const quiet = async (b, re, ms, name) => check(!(await waitChat(b, re, ms)), name);
  await home();
  await say(S, '/duel arenalar', /test1 .*Evet/, 'Eski arena hazir');

  await say(S, '/duelsira set sil Eski', /Set silindi/, 'Eski set silindi');

  // --- NPC blok gibi kati
  const isBlock = (x, y, z, b) => test(`if block ${x} ${y} ${z} minecraft:${b}`);
  check(await isBlock(0, -60, 0, 'barrier') && await isBlock(0, -59, 0, 'barrier'), 'Eski surumden kalan NPC de kati oldu (2 blok)');
  check(await isBlock(1, -60, 0, 'air') && await isBlock(0, -58, 0, 'air'), 'Yalnizca kendi blogu dolu');
  const npcAt = (b, x, y, z) => b.blockAt(new Vec3(x, y, z));
  let hitw = waitChat(A, /Duel sırasına girdin/);
  await A.activateBlock(npcAt(A, 0, -59, 0)).catch((e) => log(e.message));
  check(await hitw, 'NPC bloguna sag tik siraya aliyor');
  await sleep(800);
  hitw = waitChat(A, /OZEL CIKIS YAZISI/);
  await A.activateBlock(npcAt(A, 0, -60, 0)).catch((e) => log(e.message));
  check(await hitw, 'Tekrar sag tik siradan cikariyor');
  await goto(S, 20.5, 20.5, -90);
  await say(S, '/duelsira ekle iron_golem', /NPC'si oluşturuldu: npc2/, 'Ikinci NPC');
  check(await until(() => Math.hypot(S.entity.position.x - 21.5, S.entity.position.z - 20.5) < 0.1), 'Ekleyen NPC nin onune alindi: ' + S.entity.position);
  check(await isBlock(20, -60, 20, 'barrier') && await isBlock(20, -58, 20, 'barrier') && await isBlock(21, -60, 20, 'air'), 'Demir golem 3 blok yuksek, tek blok genis');
  const golem = S.nearestEntity((e) => e.name === 'iron_golem');
  check(golem && Math.abs(golem.position.x - 20.5) < 0.01 && Math.abs(golem.position.z - 20.5) < 0.01, 'Blogun tam ortasinda');
  cmd('setblock 20 -60 20 minecraft:air');
  check(await until(() => isBlock(20, -60, 20, 'barrier'), 8000), 'Silinen bariyer geri geldi');
  await say(S, '/duelsira kaldır npc2', /NPC kaldırıldı: npc2/, 'NPC kaldirildi');
  check(await isBlock(20, -60, 20, 'air') && await isBlock(20, -58, 20, 'air'), 'Bariyeri de silindi');
  await goto(S, 5.5, 5.5);
  await sleep(500);

  await join(A, /Duel sırasına girdin/, 'Hic set yokken eskisi gibi siraya girilir');
  await say(A, '/duelsira ayrıl', /OZEL CIKIS YAZISI/, 'Degistirilen yazi kullaniliyor');

  // --- Menuden set ekleme
  wear('Yetkili', { head: 'Odin', chest: 'Odin', legs: 'Odin', feet: 'Odin' });
  await sleep(800);
  let w = await openWindow(S, '/duelsira set');
  check(w && w.slots[49] && w.slots[49].name === 'lime_dye', 'Set menusu acildi');
  let ask = waitChat(S, /Setin adını sohbete yaz/);
  await click(S, 49);
  check(await ask, 'Ad soruldu');
  const leak = waitChat(A, /Odin/, 2500);
  let made = waitChat(S, /Set oluşturuldu: Odin/);
  let edit = waitWindow(S);
  S.chat('&6Odin');
  check(await made && await edit, 'Odin seti olusturuldu, duzenleme menusu acildi');
  check(!(await leak), 'Yazilan ad sohbete dusmedi');
  await sleep(300);
  await Promise.all([click(S, 47), (async () => check(await waitChat(S, /Üstündeki 4 parça/), 'Giyili 4 parca eklendi'))()]);
  S.closeWindow(S.currentWindow);
  await sleep(500);

  for (const slot of Object.keys(TYPES)) cmd(`give Yetkili ${armor('Yeti', slot)}`);
  cmd('give Yetkili minecraft:stick 1');
  await sleep(1000);
  edit = waitWindow(S);
  await say(S, '/duelsira set ekle &bYeti', /Set oluşturuldu: Yeti/, 'Yeti seti komutla olusturuldu');
  w = await edit;
  await sleep(300);
  for (let i = 54; i < w.slots.length; i++) {
    if (w.slots[i] && /^diamond_/.test(w.slots[i].name)) { await click(S, i); await sleep(350); }
  }
  check(await until(() => [0, 1, 2, 3].every((i) => S.currentWindow.slots[i] && /^diamond_/.test(S.currentWindow.slots[i].name))), 'Envanterden tiklanan 4 parca eklendi');
  const stick = w.slots.findIndex((x, i) => i >= 54 && x && x.name === 'stick');
  await Promise.all([click(S, stick), (async () => check(await waitChat(S, /zırh parçası değil/), 'Zirh olmayan reddedildi'))()]);
  await sleep(300);
  await Promise.all([click(S, 47), (async () => check(await waitChat(S, /zaten Odin setinde/), 'Bir parca iki sete eklenemiyor'))()]);
  S.closeWindow(S.currentWindow);
  await sleep(500);
  check(S.inventory.items().filter((i) => /^diamond_/.test(i.name)).length === 4, 'Eklenen esyalar yetkilide kaldi');
  await say(S, '/duelsira set ekle YETI', /zaten var/, 'Ayni adla ikinci set yok');

  // --- Kim girebilir
  wear('BotA', {});
  await sleep(600);
  await join(A, /üstünde en az 1 parça set giyili olmalı.*Odin.*Yeti/, 'Setsiz giremiyor');
  cmd(`item replace entity BotA armor.head with minecraft:netherite_helmet{display:{Name:'{"text":"Odin Kaskı"}'}}`);
  await sleep(1000);
  await join(A, /set giyili olmalı/, 'Orste ayni ad verilen sahte parca sayilmiyor');
  wear('BotA', {});
  cmd(`give BotA ${armor('Odin', 'head')}`);
  await sleep(1000);
  await join(A, /set giyili olmalı/, 'Envanterde duran, giyilmeyen parca sayilmiyor');

  // --- Baskin set: 2 Odin + 1 Yeti = Odin; 3 Yeti + 1 Odin = Yeti
  wear('BotA', { head: 'Odin', chest: 'Odin', legs: 'Yeti' });
  wear('BotB', { head: 'Yeti', chest: 'Yeti', legs: 'Yeti', feet: 'Odin' });
  wear('BotC', { head: 'Odin', chest: 'Odin', legs: 'Odin', feet: 'Odin' });
  await sleep(1000);
  await say(S, '/duelsira set kontrol BotA', /BotA üzerinde: Odin \(2 parça\)/, 'Yetkili algilanan seti gorebiliyor');
  await join(A, /Odin sırasına girdin! Bu sırada 1 kişi/, 'A: 2 Odin + 1 Yeti = Odin sirasi');
  await join(B, /Yeti sırasına girdin! Bu sırada 1 kişi/, 'B: 3 Yeti + 1 Odin = Yeti sirasi');
  await quiet(A, /eşleştin/, 3000, 'Odin ve Yeti siralari karismiyor');
  let m = waitChat(A, /BotC oyuncusuyla eşleştin/);
  useNpc(C);
  check(await m, '2 parcali ile 4 parcali ayni Odin sirasinda eslesti');

  // --- Eslesme sorusu acikken shulker alma
  m = waitChat(C, /shulker kutusu aldığın için duel sırasından çıkarıldın/);
  let back = waitChat(A, /Tekrar duel sırasının başına/);
  cmd('give BotC minecraft:red_shulker_box 1');
  check(await m && await back, 'Eslesmede shulker alan cikarildi, rakibi siraya dondu');
  await sleep(500);
  await join(C, /shulker kutusu varken duel sırasına giremezsin/, 'Shulker varken giremiyor');
  await quiet(C, /duel sıra/i, 2500, 'Sirada degilken kontrol edilmiyor');

  // --- Sirada beklerken shulker alma (yerden)
  m = waitChat(A, /shulker kutusu aldığın için/);
  cmd('give BotA minecraft:shulker_box 1');
  check(await m, 'Sirada beklerken shulker alan cikarildi');

  // --- Sirada set degistirme (B Yeti olarak bekliyor)
  wear('BotA', { head: 'Odin', chest: 'Odin', legs: 'Yeti' });
  await sleep(1300);
  await join(A, /Odin sırasına girdin/, 'A tekrar Odin sirasinda');
  m = waitChat(A, /BotB oyuncusuyla eşleştin/);
  cmd(`item replace entity BotA armor.head with ${armor('Yeti', 'head')}`);
  check(await m, 'Sirada seti Yetiye donunce Yeti bekleyenle eslesti');
  m = waitChat(A, /Eşleştikten sonra setini değiştirdiğin için/);
  back = waitChat(B, /Tekrar duel sırasının başına/);
  for (const slot of ['head', 'legs']) cmd(`item replace entity BotA armor.${slot} with ${armor('Odin', slot)}`);
  check(await m && await back, 'Eslesince seti degistiren cikarildi');
  m = waitChat(B, /yeterli set parçası kalmadığı için/, 8000);
  cmd('clear BotB');
  check(await m, 'Zirhini cikaran siradan cikti');

  // --- Sira onceligi: arena doluyken A(2) C(4) B(2) sirayla girer, parca sayisina bakilmaz
  const full = (s) => ({ head: s, chest: s, legs: s, feet: s });
  wear('BotA', { head: 'Odin', chest: 'Odin' });
  wear('BotB', { legs: 'Odin', feet: 'Odin' });
  wear('BotC', full('Odin'));
  wear('BotD', full('Yeti'));
  wear('BotE', full('Yeti'));
  await sleep(1500);
  m = waitChat(D, /BotE oyuncusuyla eşleştin/);
  useNpc(D);
  await sleep(400);
  useNpc(E);
  check(await m, 'Iki Yeti eslesti, tek arena ayrildi');
  const pair = waitChat(A, /(BotB|BotC) oyuncusuyla eşleştin/, 15000);
  for (const b of [A, C, B]) { useNpc(b); await sleep(300); }
  D.chat('/duelsira hayır');
  const who = await pair;
  check(who && /BotC/.test(who), 'A(2 parca) sirada ikinci olan C(4 parca) ile eslesti (' + who + ')');
  await join(D, /BotE ile son eşleşmeniz reddedilmişti/, 'Reddedilen kisiyle neden eslesmedigi soyleniyor');
  useNpc(B); // B siradan ciksin
  await sleep(500);

  // --- Duel basladiktan sonra kontrol yok
  m = waitChat(A, /Duel başlıyor/);
  A.chat('/duelsira evet');
  await sleep(300);
  C.chat('/duelsira evet');
  check(await m, 'Duel basladi');
  cmd('give BotA minecraft:shulker_box 1');
  for (const slot of Object.keys(TYPES)) cmd(`item replace entity BotC armor.${slot} with minecraft:air`);
  await sleep(6500);
  check(inArena(A) && inArena(C), 'Duelde shulker ve set kontrolu yok');
  m = waitChat(A, /Duelloyu kazandın/);
  cmd('kill BotC');
  check(await m, 'Duel bitti');
  check(await until(() => near(A, 30.5, 30.5), 10000), 'Kazanan eski ayardaki lobiye gitti');

  // --- Set silme ve kalicilik
  check(await cmdExpect('duel reload', /2 duel sirasi seti yuklendi/), 'Setler diskte');
  await say(S, '/duelsira set sil odin', /Set silindi: Odin/, 'Set silindi');
  [S, A, B, C, D, E].forEach((b) => b.quit());
  await sleep(1500);
  check(await stopServer(), 'Sunucu duzgun kapandi');
}

run(main);
