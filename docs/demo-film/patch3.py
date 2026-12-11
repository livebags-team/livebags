h=open('film2_head.html').read()
h=h.replace('<div id="endWord"><span class="accent">live</span>bags</div>','<div id="endWord"><span class="accent">Live</span>Bags</div>')
h=h.replace('<div style="font-size:14px;color:#8B98A9;font-weight:500">$100 paper bag · entry $0.00001842</div>','<div id="sub" style="font-size:14px;color:#8B98A9;font-weight:500">Wallet bag · 31.7M BONK · entry $0.00001842</div>')
h=h.replace('<div id="bezel"></div><div id="sideBtn"></div>','<div id="bezel"></div><div id="sideBtn"></div><div id="thumb"></div>')
h=h.replace('</style>','''  #thumb { position: absolute; right: -150px; top: 214px; width: 150px; height: 120px; border-radius: 60px 50px 50px 60px;
           background: linear-gradient(90deg, #E7B48F, #C98C68); box-shadow: inset 8px 0 14px rgba(255,255,255,0.25), 0 10px 30px rgba(0,0,0,0.5); opacity: 0; }
  #thumb::after { content: ""; position: absolute; left: 10px; top: 22px; width: 44px; height: 76px; border-radius: 22px; background: rgba(255,230,210,0.55); }
</style>''')
assert h.count('id="thumb"')==1 and 'Live</span>Bags' in h and 'id="sub"' in h
open('film3_head.html','w').write(h)

s=open('film2_script.js').read()
def rep(a,b,cnt=1):
    global s
    assert s.count(a)==cnt,(a,s.count(a)); s=s.replace(a,b)
rep("""  if (t < T.hit) {
    const z = eIO(seg(t, 0.25, 1.55));""","""  if (false) {
    const z = eIO(seg(t, 0.25, 1.55));""")
rep("""  if (t >= T.dropout && t < T.drop) {
    const z = t < T.zip0""","""  if (false) {
    const z = t < T.zip0""")
rep("const inPhone = (t >= T.hit && t < T.dropout) || (t >= T.drop && t < T.end + 0.4);","const inPhone = true;")
rep("""  if (t >= T.drop && t < T.mont) { const k = eBack""","""  const CARD = (s2) => [-415, -10 + 66 * s2];
  if (t < T.hit) { const s2 = lerp(2.75, 2.9, t / T.hit); [px, py] = CARD(s2); sc = s2; ry = -3; rx = 2; }
  if (t >= T.dropout && t < T.drop) {
    const k = eIO(seg(t, T.dropout, T.zip0)); const s2 = lerp(1.18, 2.75, k) + 0.12 * seg(t, T.zip0, T.drop);
    const c = CARD(s2); px = lerp(-40, c[0], k); py = lerp(30, c[1], k); sc = s2; ry = lerp(-10, -3, k); rx = 2;
  }
  if (t >= T.drop && t < T.mont) { const k = eBack""")
rep("""    if (t > T.end) { const k = eIn(seg(t, T.end, T.end + 0.4)); py = k * 1100; }""","""    if (t > T.end) { const k = eIO(seg(t, T.end, T.end + 0.55)); px = lerp(120, -760, k); ry = lerp(-14, 12, k); sc = lerp(1, 0.96, k); rz = 0; }""")
rep("[T.approved, 0.25]].forEach","[T.approved, 0.25], [T.zip1, 0.3], [T.end + 2.32, 0.2]].forEach")
rep("""c = cap([{ html: 'Tap Bagsy.', dy: 0, big: true }, { html: 'He zips half way. Seed Vault opens.', dy: 120, sub: true }]""","""c = cap([{ html: 'Tap Bagsy.', dy: 0, big: true }, { html: 'He zips halfway. Seed Vault slides up.', dy: 120, sub: true }]""")
rep("""c = cap([{ html: 'Double-press.', dy: 0, big: true }, { html: 'Thumb.', dy: 100, big: true }]""","""c = cap([{ html: 'Double-tap.', dy: 0, big: true }, { html: 'Thumb on.', dy: 100, big: true }, { html: 'Signed by the side-button fingerprint sensor', dy: 210, sub: true }]""")
rep("""  const card = $('card');
  card.style.opacity = t < T.drop ? 1 : 0; card.style.transform = 'none';""","""  const card = $('card');
  const endBag = t >= T.end;
  card.style.opacity = (t < T.drop || (endBag && t < T.end + 2.35)) ? 1 : 0; card.style.transform = 'none';
  $('sym').textContent = endBag ? 'WIF' : 'BONK'; document.querySelector('#card .coin').textContent = endBag ? 'W' : 'B';
  $('sub').textContent = endBag ? 'Wallet bag · 48.2 WIF · entry $1.912' : 'Wallet bag · 31.7M BONK · entry $0.00001842';""")
rep("""  const pct = t < T.feat ? 2.14""","""  const pct = t >= T.end ? 2.31 : t < T.hit ? 4.82 : t < T.feat ? 2.14""")
rep("""  let zip = 0;
  if (t >= T.tap) zip = lerp(0, 0.5, eOut(seg(t, T.tap, T.tap + 0.25)));
  $('cardBagsy').style.transform = `scale(${t >= T.tap && t < T.dropout ? 1.1 : 1})`;
  $('cardBagsy').innerHTML = bagsy(zip, { mood: pct > 4.5 ? 'hype' : 'happy' });""","""  let zip = 0, bo = { mood: pct > 4.5 ? 'hype' : 'happy' }, bs = 1;
  if (t < T.hit) { zip = eIO(seg(t, 0.25, 1.55)); bo = { mood: 'hype', coinDrop: seg(t, 1.2, 1.6), wink: t > 1.6, sparkle: seg(t, 1.6, T.hit) }; bs = 1.15; }
  else if (t >= T.tap && t < T.zip0) { zip = lerp(0, 0.5, eOut(seg(t, T.tap, T.tap + 0.25))); bs = 1.1; }
  else if (t >= T.zip0 && t < T.drop) { zip = lerp(0.5, 1, eIO(seg(t, T.zip0, T.zip1))); bo = { mood: 'hype', coinDrop: seg(t, T.zip0 + 0.6, T.zip1), wink: t > T.zip1, sparkle: seg(t, T.zip1, T.drop) }; bs = 1.15 + 0.08 * Math.sin(Math.PI * seg(t, T.zip1, T.zip1 + 0.25)); }
  else if (endBag) { zip = eIO(seg(t, T.end + 1.6, T.end + 2.3)); bo = { mood: 'happy', wink: t > T.end + 2.3 }; }
  $('cardBagsy').style.transform = `scale(${bs})`; $('cardBagsy').style.transformOrigin = '70% 70%';
  $('cardBagsy').innerHTML = bagsy(zip, bo);""")
rep("""  if (t >= T.tap) { ptxt = '🔐 Approve in Seed Vault to zip it shut'; pcol = '#FDE68A'; }""","""  if (t < T.hit) { ptxt = t < 1.55 ? '🤐 Zipping it shut…' : '✓ Profit bagged · +$4.82'; pcol = t < 1.55 ? '#FDE68A' : '#4ADE80'; }
  if (t >= T.tap) { ptxt = '🔐 Approve in Seed Vault to zip it shut'; pcol = '#FDE68A'; }
  if (t >= T.approved) { ptxt = t < T.zip1 ? '🤐 Signed · confirming on Solana…' : '✓ Confirmed · zipped shut'; pcol = t < T.zip1 ? '#FDE68A' : '#4ADE80'; }
  if (endBag) { ptxt = t < T.end + 1.6 ? '▲ 77% of the way to take-profit' : '🤐 Zipping it shut…'; pcol = t < T.end + 1.6 ? '#22C55E' : '#FDE68A'; }""")
rep("""(t < T.print0 ? 'Double-press the side button' : 'Touch the fingerprint sensor')""","""(t < T.print0 ? 'Double-tap the side button' : 'Rest your thumb on the side button')""")
rep("""  $('sideBtn').style.boxShadow""","""  const th = $('thumb');
  const thIn = eOut(seg(t, T.press1 - 0.35, T.press1 - 0.05)) * (1 - eIn(seg(t, T.approved + 0.1, T.approved + 0.45)));
  let push = 0; [T.press1, T.press2].forEach((b) => { if (t >= b && t < b + 0.12) push = Math.sin(Math.PI * (t - b) / 0.12); });
  if (t >= T.print0 && t < T.approved) push = 0.7;
  th.style.opacity = thIn; th.style.transform = `translateX(${(1 - thIn) * 160 - push * 12}px)`;
  if (t >= T.print0 && t < T.approved) { const p = 0.5 + 0.5 * Math.sin((t - T.print0) * 18); sb = Math.max(sb, 0.45 + 0.4 * p); }
  if (t >= T.approved && t < T.approved + 0.3) sb = 1;
  $('sideBtn').style.background = sb > 0 ? `rgba(185,138,255,${0.4 + 0.6 * sb})` : '#2C313C';
  $('sideBtn').style.boxShadow""")
rep("""  res.style.opacity = t >= T.drop && t < T.mont ? 1 : 0;""","""  res.style.opacity = (t >= T.drop && t < T.mont) || t >= T.end + 2.35 ? 1 : 0;
  const r2 = t >= T.end;""")
rep("""     <div style="font-weight:700;font-size:20px;margin-top:4px">BONK +4.82% · +$4.82</div>
     <div style="font-size:14px;color:#8B98A9;margin-top:4px">Received 0.1214 SOL · confirmed on Solana</div></div>`;""","""     <div style="font-weight:700;font-size:20px;margin-top:4px">${r2 ? 'WIF +2.31% · +$2.13' : 'BONK +4.82% · +$4.82'}</div>
     <div style="font-size:14px;color:#8B98A9;margin-top:4px">Received ${r2 ? '0.5521' : '0.1214'} SOL · confirmed on Solana</div></div>`;""")
rep("""  res.style.transform = `scale(${lerp(0.85, 1, eBack(seg(t, T.drop, T.drop + 0.4)))})`;""","""  const rt0 = t >= T.end ? T.end + 2.35 : T.drop;
  res.style.transform = `scale(${lerp(0.85, 1, eBack(seg(t, rt0, rt0 + 0.4)))})`;""")
rep("""bagsy(1, { wink: true, sparkle: seg(t, T.drop, T.drop + 1), mood: 'hype' })""","""bagsy(1, { wink: true, sparkle: seg(t, rt0, rt0 + 1), mood: 'hype' })""")
rep("""    const hero = $('hero');""","""    const hero = { style: {}, set innerHTML(v) {} };""")
rep("""    $('endWord').style.left = (730 + (1 - ew) * 40) + 'px'; $('endWord').style.top = '330px';""","""    $('endWord').style.left = (860 + (1 - ew) * 40) + 'px'; $('endWord').style.top = '330px';""")
rep("""    $('endSub').style.left = '740px';""","""    $('endSub').style.left = '868px';""")
rep("""    const es = eExpo(seg(t, T.end + 2.4, T.end + 2.9));""","""    const es = eExpo(seg(t, T.end + 0.8, T.end + 1.3));""")
rep("""'<span style="color:#E6EDF3;font-weight:700">Zip your next trade.</span> &nbsp;Built for Seeker · Solana · CoinGecko API'""","""'<span style="color:#E6EDF3;font-weight:700">Zip your next trade.</span><br><span style="font-size:24px">Built for Seeker · Solana · CoinGecko API</span>'""")
open('film3_script.js','w').write(s)
print("patched")
