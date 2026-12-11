h=open('film4_head.html').read()
def hr(a,b):
    global h
    assert h.count(a)==1,a; h=h.replace(a,b)
hr("const tp = 6, sl = 5;","const tp = 40, sl = 25;")
hr("Wallet bag · 31.7M BONK · entry $0.00001842","Wallet bag · 5.43M BONK · entry $0.00001842")
hr('<div id="intro"></div>','<div id="intro"></div><div id="hapset" style="position:absolute;left:120px;top:600px"></div>')
open('film5_head.html','w').write(h)

s=open('film4_script.js').read()
def rep(a,b,cnt=1):
    global s
    assert s.count(a)==cnt,(a[:70],s.count(a)); s=s.replace(a,b)
# --- lock screen only: no pull-down panel
rep("const shadeK = t >= T.ready && t < T.mont ? eOut(seg(t, T.ready + 0.45, T.ready + 0.85)) : 0;","const shadeK = 0;")
rep("sw.style.opacity = t > T.ready + 0.2 && t < T.ready + 1.0 ? Math.min(1, swk * 6, (T.ready + 1.0 - t) * 6) : 0;","sw.style.opacity = 0;")
rep("const CARD = (s2) => [-415, -10 - 38 * s2];","const CARD = (s2) => [-415, -10 + 2 * s2];")
rep("{ html: 'Pull down. Your bag is right there.', dy: 120, sub: true }","{ html: 'Close the trade right from your lock screen.', dy: 120, sub: true }")
# --- bigger moves: haptics every +10%, take-profit at +40%
rep("const pct = t >= T.end ? 2.31 : t < T.feat ? 2.14 : t < T.ready ? 2.14 + 2.68 * eIO(seg(t, T.feat, T.ready)) + 0.12 * Math.sin(t * 9) * (t < T.ready - 0.3 ? 1 : 0) : 4.82;",
"""const KP = [[T.feat, 6.4], [T.f2, 10.0], [T.f2 + 2 * B, 20.0], [T.f3, 30.0], [T.ready, 32.4]];
  let pct = 6.4;
  if (t >= T.end) pct = 2.31; else if (t >= T.ready) pct = 32.4; else if (t >= T.feat) {
    for (let i = 0; i < KP.length - 1; i++) if (t >= KP[i][0] && t < KP[i + 1][0]) pct = lerp(KP[i][1], KP[i + 1][1], eIO(seg(t, KP[i][0], KP[i + 1][0])));
    pct += 0.35 * Math.sin(t * 9) * (t < T.ready - 0.3 ? 1 : 0);
  }""")
rep("'✓ 4.82%'","'✓ 32.40%'")
rep("${Math.round(clamp(pct / 6) * 100)}% of the way to take-profit","${Math.round(clamp(pct / 40) * 100)}% of the way to take-profit")
rep("'Wallet bag · 31.7M BONK · entry $0.00001842'","'Wallet bag · 5.43M BONK · entry $0.00001842'")
rep("31,734,120 BONK","5,428,881 BONK")
rep("≈ 0.1216 SOL","≈ 0.9259 SOL")
rep("'BONK +4.82% · +$4.82'","'BONK +32.40% · +$32.40'")
rep("${r2 ? '0.5521' : '0.1214'}","${r2 ? '0.5521' : '0.9251'}")
rep(">+4.82%</div>",">+32.40%</div>")
rep("['BONK', '+4.82%', '#22C55E']","['BONK', '+32.40%', '#22C55E']")
# haptic toasts on the card
rep("""  if (t >= T.tap) { ptxt = '🔐 Approve""","""  [[T.f2, '+10%'], [T.f2 + 2 * B, '+20%'], [T.f3, '+30%']].forEach(([b, l]) => { if (t >= b && t < b + 0.85) { ptxt = `📳 ${l} · you felt that`; pcol = '#C4B5FD'; } });
  if (t >= T.tap) { ptxt = '🔐 Approve""")
# caption + customisable haptic step chips
rep("""{ html: 'A haptic pulse on every 1% move', dy: 120, sub: true }""","""{ html: 'A haptic pulse every +10% · your step, your choice', dy: 120, sub: true }""")
rep("""  // big drop title""","""  const hs = $('hapset');
  if (t >= T.f2 && t < T.f3) {
    const a = eExpo(seg(t, T.f2 + 0.25, T.f2 + 0.6)) * (1 - eIn(seg(t, T.f3 - 0.2, T.f3)));
    const sel = t < T.f2 + 2 * B - 0.3 ? 1 : 1;
    const steps = ['5%', '10%', '25%', '50%', 'Custom'];
    const hop = seg(t, T.f2 + 0.9, T.f2 + 1.15);   // selection hops 5% -> 10%
    hs.style.opacity = a; hs.style.transform = `translateY(${(1 - a) * 20}px)`;
    hs.innerHTML = `<div style="font-size:20px;color:#8B98A9;font-weight:600;margin-bottom:12px">Haptic step</div><div style="display:flex;gap:12px">` +
      steps.map((x, i) => { const on = (i === 0 && hop < 0.5) || (i === 1 && hop >= 0.5);
        return `<div style="padding:12px 22px;border-radius:999px;font-size:24px;font-weight:700;${on ? 'background:#B98AFF;color:#160B2E;transform:scale(1.08)' : 'background:#1C2030;color:#C9CED8;border:1.5px solid #2E3446'}">${x}</div>`; }).join('') + `</div>`;
  } else { hs.style.opacity = 0; hs.innerHTML = ''; }
  // big drop title""")
open('film5_script.js','w').write(s)
print('ok')
