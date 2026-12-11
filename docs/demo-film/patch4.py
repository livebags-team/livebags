h=open('film3_head.html').read()
h=h.replace('<div id="card">','<div id="shade"></div><div id="card">',1)
h=h.replace('<div id="touch"></div>','<div id="touch"></div><div id="swipe"></div>',1)
h=h.replace('</style>','''  #shade { position: absolute; inset: 0; background: rgba(10,12,18,0.96); opacity: 0; }
  #shade .qs { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; padding: 0 18px; }
  #shade .tile { height: 58px; border-radius: 29px; background: #262A35; display: flex; align-items: center; gap: 10px; padding: 0 16px; font-size: 15px; font-weight: 600; color: #DDE1EA; }
  #shade .tile.on { background: #CDB8FF; color: #1B1030; }
  #shade .dot { width: 22px; height: 22px; border-radius: 50%; border: 2px solid currentColor; }
  #swipe { position: absolute; width: 34px; height: 34px; border-radius: 50%; background: rgba(255,255,255,0.22); border: 1.5px solid rgba(255,255,255,0.8); opacity: 0; }
  #sideBtn { background: linear-gradient(180deg, #9FB4C8, #5E6E80 40%, #C9D6E3 60%, #6D7C8C) !important; }
  #intro { position: absolute; left: 120px; top: 0; }
</style>''')
h=h.replace('<div id="bigZip"></div>','<div id="intro"></div><div id="bigZip"></div>',1)
assert h.count('id="shade"')==1 and h.count('id="intro"')==1
open('film4_head.html','w').write(h)

s=open('film3_script.js').read()
def rep(a,b,cnt=1):
    global s
    assert s.count(a)==cnt,(a[:80],s.count(a)); s=s.replace(a,b)
# ---- intro: phone centred, screen in always-on mode, then wakes on the hit
rep("if (t < T.hit) { const s2 = lerp(2.35, 2.5, t / T.hit); [px, py] = CARD(s2); sc = s2; ry = -3; rx = 2; }",
"""if (t < T.hit) { const k = t / T.hit; px = -415; py = lerp(40, 10, k); sc = lerp(0.98, 1.06, k); ry = lerp(-24, -6, k); rx = 4; }
  if (t >= T.hit && t < T.feat) { const k = eIO(seg(t, T.hit, T.hit + 0.6)); px = lerp(-415, 0, k); sc = lerp(1.06, 1, k); ry = lerp(-6, -16, k); }""")
rep("if (t >= T.hit && t < T.feat) { const k = eBack(seg(t, T.hit, T.hit + 0.55)); py = (1 - k) * 700; ry = lerp(-40, -16, eOut(seg(t, T.hit, T.hit + 0.7))); }","")
# ---- no zip in the intro; Bagsy breathes
rep("if (t < T.hit) { zip = eIO(seg(t, 0.25, 1.55)); bo = { mood: 'hype', coinDrop: seg(t, 1.2, 1.6), wink: t > 1.6, sparkle: seg(t, 1.6, T.hit) }; bs = 1.15; }",
"if (t < T.tap) { bs = 1 + 0.05 * breath; }")
rep("if (t < T.hit) { ptxt = t < 1.55 ? '🤐 Zipping it shut…' : '✓ Profit bagged · +$4.82'; pcol = t < 1.55 ? '#FDE68A' : '#4ADE80'; }","")
rep("const pct = t >= T.end ? 2.31 : t < T.hit ? 4.82 : t < T.feat ? 2.14","const pct = t >= T.end ? 2.31 : t < T.feat ? 2.14")
# ---- breathing, always-on display, notification shade, swipe
rep("""  const card = $('card');""","""  const card = $('card');
  const ph = ((t + 10) % (2 * B)) / (2 * B);
  const breath = Math.exp(-Math.pow((ph - 0.08) / 0.06, 2)) + 0.6 * Math.exp(-Math.pow((ph - 0.24) / 0.06, 2));   // lub-dub
  const glowK = t < T.ready ? (t < T.feat ? 0.6 : 1) : 0.35;
  card.style.boxShadow = `0 0 ${20 + 40 * breath * glowK}px rgba(153,69,255,${0.25 + 0.45 * breath * glowK}), 0 0 0 ${1 + 1.5 * breath * glowK}px rgba(185,138,255,${0.35 + 0.4 * breath * glowK})`;
  const aod = 1 - eOut(seg(t, T.hit - 0.08, T.hit + 0.12));
  $('screen').style.filter = aod > 0.001 ? `grayscale(${0.85 * aod}) brightness(${1 - 0.62 * aod})` : 'none';
  const shadeK = t >= T.ready && t < T.mont ? eOut(seg(t, T.ready + 0.45, T.ready + 0.85)) : 0;
  const sh2 = $('shade');
  sh2.style.opacity = shadeK; sh2.style.transform = `translateY(${(shadeK - 1) * 60}px)`;
  if (shadeK > 0) sh2.innerHTML = `<div style="height:64px"></div>
     <div style="display:flex;justify-content:space-between;padding:0 24px 12px;color:#C9CED8;font-size:15px"><span>Fri, Dec 11</span><span>⚙</span></div>
     <div class="qs"><div class="tile on"><div class="dot"></div>Internet</div><div class="tile on"><div class="dot"></div>Bluetooth</div>
     <div class="tile"><div class="dot"></div>Do Not Disturb</div><div class="tile"><div class="dot"></div>Flashlight</div></div>
     <div style="margin:16px 26px 0;height:6px;border-radius:3px;background:#262A35"><div style="width:62%;height:6px;border-radius:3px;background:#CDB8FF"></div></div>`;
  $('lockTime').style.visibility = shadeK > 0.5 ? 'hidden' : 'visible'; $('lockDate').style.visibility = shadeK > 0.5 ? 'hidden' : 'visible';
  card.style.top = (270 + 40 * shadeK) + 'px';
  $('result').style.top = (270 + 40 * shadeK) + 'px';
  const sw = $('swipe');
  const swk = seg(t, T.ready + 0.25, T.ready + 0.85);
  sw.style.opacity = t > T.ready + 0.2 && t < T.ready + 1.0 ? Math.min(1, swk * 6, (T.ready + 1.0 - t) * 6) : 0;
  sw.style.left = (110 - 17) + 'px'; sw.style.top = (28 + 520 * eIO(swk) - 17) + 'px';""")
# ---- captions
rep("""if (t >= T.hit + 0.1 && t < T.feat) c = cap([{ html: 'Your Solana trades,', dy: 0 }, { html: '<span class="accent">live</span> on your', dy: 84 }, { html: 'lock screen.', dy: 168 }], t, T.hit + 0.15, 380, T.feat);""",
"""if (t >= T.hit + 0.1 && t < T.feat) c = cap([{ html: 'Your Solana trades,', dy: 0, sub: true }, { html: 'live on your Seeker’s lock screen.', dy: 44, sub: true }], t, T.hit + 0.5, 640, T.feat);""")
rep("""c = cap([{ html: 'Every tick.', dy: 0, big: true }, { html: 'Live prices by CoinGecko API', dy: 120, sub: true }]""",
"""c = cap([{ html: 'Your bags are <span class="accent">live</span>.', dy: 0, big: true }, { html: 'Breathing with every tick · prices by CoinGecko API', dy: 120, sub: true }]""")
rep("""c = cap([{ html: 'Every <span class="accent">1%</span>.', dy: 0, big: true }, { html: 'Felt as a haptic, on the beat of the market', dy: 120, sub: true }]""",
"""c = cap([{ html: '<span class="accent">Feel</span> your bags.', dy: 0, big: true }, { html: 'A haptic pulse on every 1% move', dy: 120, sub: true }]""")
rep("""c = cap([{ html: 'Every <span class="green">milestone</span>.', dy: 0, big: true }, { html: '25 · 50 · 75% of the way to take-profit', dy: 120, sub: true }]""",
"""c = cap([{ html: 'Watch them <span class="green">grow</span>.', dy: 0, big: true }, { html: 'Milestones at 25 · 50 · 75% of your take-profit', dy: 120, sub: true }]""")
rep("""c = cap([{ html: 'Ready to', dy: 0, big: true }, { html: 'take profit?', dy: 100, big: true }]""",
"""c = cap([{ html: 'No app to open.', dy: 0, big: true }, { html: 'Pull down. Your bag is right there.', dy: 120, sub: true }]""")
rep("""c = cap([{ html: 'Tap Bagsy.', dy: 0, big: true }, { html: 'He zips halfway. Seed Vault slides up.', dy: 120, sub: true }]""",
"""c = cap([{ html: 'Tap Bagsy.', dy: 0, big: true }, { html: 'Secure the profit from the notification.', dy: 120, sub: true }]""")
rep("""<div style="font-size:40px;letter-spacing:-1px;font-weight:700;color:#E6EDF3;margin-top:24px;opacity:${eExpo(seg(t, T.drop + 0.3, T.drop + 0.8)) * out}">Zipped shut. Settled on-chain.</div>""",
"""<div style="font-size:40px;letter-spacing:-1px;font-weight:700;color:#E6EDF3;margin-top:24px;opacity:${eExpo(seg(t, T.drop + 0.3, T.drop + 0.8)) * out}">Zipped shut. Settled on Solana.</div>
      <div style="font-size:30px;letter-spacing:-0.5px;font-weight:500;color:#8B98A9;margin-top:10px;opacity:${eExpo(seg(t, T.drop + 0.9, T.drop + 1.4)) * out}">The app never opened.</div>""")
# ---- intro titles
rep("""  // big drop title""","""  const it = $('intro');
  if (t < T.feat) {
    const a = eExpo(seg(t, 0.45, 1.0)) * (1 - eIn(seg(t, T.feat - 0.25, T.feat)));
    const w = eBack(seg(t, T.hit, T.hit + 0.4));
    const wOut = 1 - eIn(seg(t, T.feat - 0.25, T.feat));
    it.style.top = '360px';
    it.innerHTML = `<div style="font-size:40px;font-weight:600;color:#8B98A9;letter-spacing:-0.5px;opacity:${a};transform:translateY(${(1 - eExpo(seg(t, 0.45, 1.0))) * 20}px)">Introducing</div>
      <div style="font-size:${170 * lerp(1.2, 1, w)}px;font-weight:700;letter-spacing:-7px;line-height:1.05;opacity:${clamp(w * 3) * wOut}"><span class="accent">Live</span>Bags</div>`;
  } else it.innerHTML = '';
  // big drop title""")
open('film4_script.js','w').write(s)
print('ok')
