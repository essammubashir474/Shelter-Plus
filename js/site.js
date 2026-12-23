/* Shelter Plus website. No libraries, no requests to anyone else. Everything works without this file too. */
(() => {
  'use strict';
  const doc = document.documentElement, $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const still = matchMedia('(prefers-reduced-motion: reduce)');
  const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v)), part = (v, a, b) => clamp((v - a) / (b - a)), ease = (t) => 1 - (1 - t) ** 3, smooth = (t) => t * t * (3 - 2 * t);
  const day = () => doc.dataset.theme === 'day';
  const onTheme = [];

  /* ---- light switch ---- */
  const sw = $('.switch');
  if (sw) {
    const show = () => sw.setAttribute('aria-checked', String(day()));
    show();
    sw.addEventListener('click', () => {
      const go = () => { doc.dataset.theme = day() ? 'night' : 'day'; show(); onTheme.forEach((f) => f()); };
      try { localStorage.setItem('shelter-light', day() ? 'night' : 'day'); } catch { /* private window: fine */ }
      const b = sw.getBoundingClientRect(); doc.style.setProperty('--sx', b.x + b.width / 2 + 'px'); doc.style.setProperty('--sy', b.y + b.height / 2 + 'px');
      if (document.startViewTransition && !still.matches && !doc.classList.contains('frozen')) document.startViewTransition(go); else go();
    });
    matchMedia('(prefers-color-scheme: light)').addEventListener?.('change', (e) => { let t = null; try { t = localStorage.getItem('shelter-light'); } catch { /* */ } if (!t) { doc.dataset.theme = e.matches ? 'day' : 'night'; show(); onTheme.forEach((f) => f()); } });
  }

  /* ---- top bar, room lights, lift ---- */
  const bar = $('.bar'), house = $('#house');
  const onScroll = []; let ticking = false;
  const run = () => { ticking = false; onScroll.forEach((f) => f()); };
  addEventListener('scroll', () => { if (!ticking) { ticking = true; requestAnimationFrame(run); } }, { passive: true });
  addEventListener('resize', () => { if (!ticking) { ticking = true; requestAnimationFrame(run); } });
  if (document.body.classList.contains('home')) {
    onScroll.push(() => bar.classList.toggle('on', scrollY > innerHeight * .5));
    // the bar takes the colour of what lies under it: sky, wall, ice or earth
    const cellar = $('#cellar'); let was = null, y0 = scrollY, way = 0;
    onScroll.push(() => {
      const b = house.getBoundingClientRect(), w = innerWidth, small = w < 900, z = b.top > (small ? -14 : -.36 * Math.min(560, w * .36)) ? 'on-sky' : b.bottom < (small ? 60 : w * .1) ? 'on-deep' : cellar.getBoundingClientRect().top < 40 ? 'on-cold' : '';
      if (z !== was) { doc.classList.remove('on-sky', 'on-cold', 'on-deep'); if (z) doc.classList.add(z); was = z; }
      // the lift makes itself small while somebody reads downwards
      const d = scrollY - y0; y0 = scrollY; way = d * way > 0 ? way + d : d; if (way > 60) doc.classList.add('down'); else if (way < -30) doc.classList.remove('down');
    });
  }
  if ('IntersectionObserver' in window) {
    const lights = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { e.target.classList.add('lit'); lights.unobserve(e.target); } }), { threshold: .3 });
    $$('.pic').forEach((p) => p.classList.contains('lit') || lights.observe(p));
    const plate = $('.plate'), floors = $$('[data-n]');
    if (plate && floors.length) {
      const here = new IntersectionObserver((es) => es.forEach((e) => { if (!e.isIntersecting) return; plate.textContent = e.target.dataset.n; $$('#lift [data-floor]').forEach((a) => (a.dataset.floor === e.target.id ? a.setAttribute('aria-current', 'location') : a.removeAttribute('aria-current'))); }), { rootMargin: '-46% 0px -46% 0px' });
      floors.forEach((f) => here.observe(f));
      const ride = new IntersectionObserver((es) => es.forEach((e) => doc.classList.toggle('riding', e.isIntersecting)), { rootMargin: '-30% 0px -20% 0px' }); ride.observe(house);
    }
  } else $$('.pic').forEach((p) => p.classList.add('lit'));

  /* ---- windows: lift panel, large screenshots ---- */
  const open = (d) => { if (d?.showModal) { d.showModal(); return true; } return false; };
  $$('dialog').forEach((d) => { d.addEventListener('click', (e) => { if (e.target === d || e.target.closest('[data-close]')) d.close(); }); });
  const lift = $('#lift'); $('.cabin')?.addEventListener('click', (e) => { if (open(lift)) e.preventDefault(); });
  lift?.addEventListener('click', (e) => { if (e.target.closest('a')) lift.close(); });
  const big = $('#big');
  document.addEventListener('click', (e) => { const a = e.target.closest('[data-big]'); if (!a || !big || e.metaKey || e.ctrlKey) return; const i = $('img', big); i.src = a.href; i.alt = $('img', a)?.alt || ''; if (open(big)) e.preventDefault(); });

  /* ---- the wall between the two living rooms ---- */
  const twin = $('.twin'), wall = twin && $('input', twin);
  if (wall) {
    const set = () => twin.style.setProperty('--p', wall.value + '%'); wall.addEventListener('input', set); set();
    if (!still.matches && 'IntersectionObserver' in window) { let done = false, mine = true; ['pointerdown', 'keydown', 'focus'].forEach((k) => wall.addEventListener(k, () => (mine = false), { once: true })); const o = new IntersectionObserver((es) => { if (!es[0].isIntersecting || done) return; done = true; o.disconnect(); const t0 = performance.now(); const f = (t) => { if (!mine) return; const k = clamp((t - t0 - 500) / 2400); wall.value = 50 + Math.sin(k * Math.PI * 2) * 17 * (1 - k * .3); set(); if (k < 1) requestAnimationFrame(f); }; requestAnimationFrame(f); }, { threshold: .75 }); o.observe(twin); }
  }

  /* ---- snow over the first picture ---- */
  const stage = $('.stage'), flakes = $('.flakes');
  if (flakes && !still.matches) {
    const c = flakes.getContext('2d'); let W = 0, H = 0, F = [], on = true, last = 0;
    const size = () => { const d = Math.min(devicePixelRatio || 1, 1.5); W = stage.clientWidth; H = stage.clientHeight; flakes.width = W * d; flakes.height = H * d; c.setTransform(d, 0, 0, d, 0, 0); const n = Math.min(130, W * H / 6200); F = Array.from({ length: n }, (_, i) => { const z = i % 3; return { x: Math.random() * W, y: Math.random() * H, z, r: [.9, 1.6, 2.7][z] * (.7 + Math.random() * .6), v: [16, 27, 44][z] * (.8 + Math.random() * .5), s: Math.random() * 6.3, w: .3 + Math.random() * .7 }; }); };
    const draw = (t) => {
      if (!on) return; requestAnimationFrame(draw); if (t - last < (W < 700 ? 32 : 15) || doc.classList.contains('frozen')) return; const dt = Math.min(.06, (t - last) / 1000); last = t; c.clearRect(0, 0, W, H); c.fillStyle = '#fff';
      for (let z = 0; z < 3; z++) { c.globalAlpha = [.42, .62, .85][z]; c.beginPath(); for (const f of F) if (f.z === z) { f.y += f.v * dt; f.x += Math.sin(t / 1400 * f.w + f.s) * f.v * .35 * dt; if (f.y > H + 5) { f.y = -5; f.x = Math.random() * W; } if (f.x < -5) f.x = W + 4; if (f.x > W + 5) f.x = -4; c.moveTo(f.x + f.r, f.y); c.arc(f.x, f.y, f.r, 0, 6.3); } c.fill(); }
    };
    size(); let w0 = innerWidth; addEventListener('resize', () => { if (innerWidth !== w0 || Math.abs(stage.clientHeight - H) > 140) { w0 = innerWidth; size(); } });
    new IntersectionObserver((es) => { const v = es[0].isIntersecting; if (v && !on) { on = true; requestAnimationFrame(draw); } else on = v; }).observe(stage); requestAnimationFrame(draw);
  }

  /* ---- the shell cracks and opens ---- */
  const sec = $('.open'), shell = $('.shell');
  if (sec && shell && !still.matches) {
    const c = shell.getContext('2d'), scene = $('.scene'), box = $('.eggbox'), inside = $('.inside'), zoom = $('.zoom'), head = $('.head'), cta = $('.cta'), come = $('.come');
    const X = [0, .08, .16, .25, .33, .42, .5, .58, .67, .76, .85, .93, 1], Y = [.43, .47, .41, .49, .42, .48, .41, .49, .43, .48, .42, .46, .44], M = X.map((x, i) => [x, Y[i]]);
    const UA = [[.38, .3], [.29, .17], [.33, -.06]], UB = [[.61, .31], [.71, .18], [.66, -.06]], LA = [[.3, .6], [.21, .72], [.27, .86], [.23, 1.06]], LB = [[.45, .55], [.55, .68], [.47, .83], [.52, 1.06]], LC = [[.7, .61], [.79, .74], [.72, .87], [.77, 1.06]], rev = (a) => [...a].reverse();
    const P = [
      [[-.12, -.1], ...rev(UA), ...rev(M.slice(0, 5)), [-.12, .43]], [...rev(UA).slice(0, 1), ...rev(UB), ...rev(M.slice(4, 9)), ...UA.slice(0, 2)], [...rev(UB).slice(0, 1), [1.12, -.1], [1.12, .44], ...rev(M.slice(8)), ...UB.slice(0, 2)],
      [[-.12, .43], ...M.slice(0, 4), ...LA, [-.12, 1.06]], [...M.slice(3, 7), ...LB, ...rev(LA)], [...M.slice(6, 10), ...LC, ...rev(LB)], [...M.slice(9), [1.12, .44], [1.12, 1.06], ...rev(LC)],
    ];
    const C = P.map((q) => { const v = q.filter(([x, y]) => x > -.02 && x < 1.02 && y > -.02 && y < 1.02); return v.reduce((a, p) => [a[0] + p[0] / v.length, a[1] + p[1] / v.length], [0, 0]); });
    const cracks = [M, [M[4], ...UA], [M[8], ...UB], [M[3], ...LA], [M[6], ...LB], [M[9], ...LC]];
    let g = null, img = null, want = '', prev = -1;
    const load = () => { const n = `img/hero-${matchMedia('(min-aspect-ratio:1/1), (min-width:640px)').matches ? 'wide' : 'tall'}-${day() ? 'day' : 'night'}`; if (n === want) return; want = n; const i = new Image(); i.onload = () => { if (want === n) { img = i; prev = -1; tick(); } }; i.onerror = () => { if (i.src.endsWith('avif')) i.src = n + '.webp'; }; i.src = n + '.avif'; };
    const size = () => {
      const s = stage.getBoundingClientRect(), t = zoom.style.transform; zoom.style.transform = 'none'; const a = scene.getBoundingClientRect(), b = box.getBoundingClientRect(); zoom.style.transform = t; const d = Math.min(devicePixelRatio || 1, 2); shell.width = s.width * d; shell.height = s.height * d;
      g = { W: s.width, H: s.height, d, a: [a.left - s.left, a.top - s.top, a.width, a.height], x: b.left - s.left, y: b.top - s.top, w: b.width, h: b.height }; const egg = new Path2D(), cx = g.x + g.w / 2, cy = g.y + g.h * .544; egg.ellipse(cx, cy, g.w * .517, g.h * .556, 0, Math.PI, 0); egg.ellipse(cx, cy, g.w * .517, g.h * .47, 0, 0, Math.PI); g.egg = egg;
      g.p = P.map((q) => { const o = new Path2D(); q.forEach(([x, y], i) => o[i ? 'lineTo' : 'moveTo'](g.x + x * g.w, g.y + y * g.h)); o.closePath(); return o; }); g.c = C.map(([x, y]) => [g.x + x * g.w, g.y + y * g.h]); const oy = g.y + g.h * .46, ct = matchMedia('(min-aspect-ratio:3/2) and (max-height:559px)').matches ? 4 : come.offsetTop + come.offsetHeight + g.H * .012, room = g.H - ct - 14; g.S = Math.max(1, Math.min(g.W * .95 / g.w, room / g.h / 1.045, 1.3)); const eh = g.h * g.S, chimney = eh * .045; g.ty = Math.max(g.H + 1 - oy - (g.a[1] + g.a[3] - oy) * g.S, ct + chimney + (room - chimney - eh) / 2 - (oy - .46 * eh)); zoom.style.transformOrigin = `${cx}px ${oy}px`; prev = -1;
    };
    const line = (q, k) => { const pt = q.map(([x, y]) => [g.x + x * g.w, g.y + y * g.h]); let L = 0; const s = pt.slice(1).map((p, i) => { const l = Math.hypot(p[0] - pt[i][0], p[1] - pt[i][1]); L += l; return l; }); let r = L * k; c.moveTo(...pt[0]); for (let i = 0; i < s.length && r > 0; i++) { const f = Math.min(1, r / s[i]); c.lineTo(pt[i][0] + (pt[i + 1][0] - pt[i][0]) * f, pt[i][1] + (pt[i + 1][1] - pt[i][1]) * f); r -= s[i]; } };
    const tick = () => {
      if (!g) return; const r = sec.getBoundingClientRect(), p = clamp(-r.top / Math.max(1, r.height - g.H)); if (Math.abs(p - prev) < .0004) return; prev = p;
      const fade = (el, v) => { el.style.opacity = v; el.style.visibility = v < .02 ? 'hidden' : ''; };
      fade(cta, 1 - part(p, .05, .2)); fade(head, 1 - part(p, .26, .4)); head.style.transform = `translateY(${-60 * part(p, .22, .4)}px)`; come.style.opacity = part(p, .64, .76); come.style.transform = `translateY(${24 * (1 - part(p, .64, .78))}px)`;
      const fly = part(p, .4, .8), ready = img && img.complete; inside.style.opacity = ready ? (p > .385 ? 1 : 0) : part(p, .36, .5); zoom.style.transform = p > .5 ? `translateY(${(g.ty * smooth(part(p, .56, .92))).toFixed(1)}px) scale(${1 + (g.S - 1) * smooth(part(p, .56, .92))})` : p > .36 && p < .4 ? `translateX(${Math.sin(p * 900) * 2.2}px)` : 'none';
      c.setTransform(g.d, 0, 0, g.d, 0, 0); c.clearRect(0, 0, g.W, g.H); if (p < .05 || !ready) return;
      if (p >= .385 && fly < 1) {
        const e = ease(fly), glow = Math.sin(Math.PI * clamp(fly * 1.35)); if (glow > .01) { const cx = g.x + g.w / 2, cy = g.y + g.h * .45, R = g.w * (.5 + 1.1 * e), rg = c.createRadialGradient(cx, cy, 0, cx, cy, R); rg.addColorStop(0, `rgba(255,238,190,${.95 * glow})`); rg.addColorStop(.35, `rgba(255,205,110,${.55 * glow})`); rg.addColorStop(1, 'rgba(255,190,90,0)'); c.fillStyle = rg; c.fillRect(0, 0, g.W, g.H); }
        P.forEach((_, i) => {
          const [x, y] = g.c[i], dx = x - (g.x + g.w / 2), dy = y - (g.y + g.h * .45), k = 1.15 + .16 * (i % 3), R = [-.5, .1, .55, -.42, -.18, .2, .46][i]; c.save(); c.globalAlpha = 1 - part(fly, .62, .98); c.translate(x + dx * e * k * 1.5, y + dy * e * k * 1.25 + g.h * .16 * e * e); c.rotate(R * e); const s = 1 + .42 * e; c.scale(s, s); c.translate(-x, -y);
          if (e > .01) { c.save(); c.translate(-dx * .035 * Math.min(1, e * 5), -dy * .03 * Math.min(1, e * 5)); c.clip(g.egg); c.fillStyle = day() ? '#fff6e2' : '#d9cdb6'; c.fill(g.p[i]); c.restore(); }
          c.clip(g.egg); c.clip(g.p[i]); c.drawImage(img, ...g.a); c.restore();
        });
      }
      const k = part(p, .06, .32), out = 1 - part(p, .4, .5);
      if (k > 0 && out > 0) { c.save(); c.clip(g.egg); c.lineJoin = 'round'; c.lineCap = 'round'; const u = g.w / 420; for (const [w, s, a] of [[15, '255,176,64', .22], [7, '255,201,77', .5], [3.6, '60,30,4', .75], [2, '255,240,200', 1]]) { c.beginPath(); cracks.forEach((q, i) => { const z = i ? part(k, .45 + i * .035, .95) : part(k, 0, .62); if (z > 0) line(q, z); }); c.lineWidth = w * u * (.5 + .7 * k); c.strokeStyle = `rgba(${s},${a * out})`; c.stroke(); } c.restore(); }
    };
    load(); size(); tick(); onScroll.push(tick); onTheme.push(load); addEventListener('resize', () => { load(); size(); tick(); }); document.fonts?.ready.then(() => { size(); tick(); }); addEventListener('load', () => { size(); tick(); });
  }

  /* ---- the freezer: frost grows over the page ---- */
  const btn = $('[data-freeze]');
  if (btn) {
    const status = $('.freezer [data-status]'); let cv = null, c, W, H, raf = 0, thaw = null;
    const setup = () => { cv = document.createElement('canvas'); cv.className = 'frost'; cv.setAttribute('aria-hidden', 'true'); document.body.append(cv); const d = Math.min(devicePixelRatio || 1, 1.5); W = innerWidth; H = innerHeight; cv.width = W * d; cv.height = H * d; c = cv.getContext('2d'); c.setTransform(d, 0, 0, d, 0, 0); c.lineCap = 'round'; };
    const haze = (a) => { const m = Math.min(W, H), t = Math.max(46, m * .2); for (const [x0, y0, x1, y1] of [[0, 0, t, 0], [W, 0, W - t, 0], [0, 0, 0, t], [0, H, 0, H - t]]) { const q = c.createLinearGradient(x0, y0, x1, y1); q.addColorStop(0, `rgba(228,246,253,${a})`); q.addColorStop(.3, `rgba(220,242,251,${a * .56})`); q.addColorStop(.65, `rgba(214,239,250,${a * .18})`); q.addColorStop(1, 'rgba(214,239,250,0)'); c.fillStyle = q; c.fillRect(0, 0, W, H); } };
    const grow = () => {
      const T = [], m = Math.min(W, H), reach = Math.min(300, m * .46), add = (x, y, a) => T.push({ x, y, a: a + (Math.random() - .5) * 1.1, k: (Math.random() - .5) * .014, l: 0, b: 6 + Math.random() * 8, L: reach * (.28 + .72 * Math.random() ** 1.6), w: 1.7 + Math.random() * 1.3, d: 0, t: Math.random() * .75 });
      const gap = m < 600 ? 25 : 34; for (let x = 0; x < W; x += gap * (.6 + Math.random() * .8)) { add(x, -2, Math.PI / 2); add(x, H + 2, -Math.PI / 2); } for (let y = 0; y < H; y += gap * (.6 + Math.random() * .8)) { add(-2, y, 0); add(W + 2, y, Math.PI); }
      let last = performance.now(), n = 0; const v = reach / 1.7;
      const f = (t) => {
        const dt = Math.min(.045, (t - last) / 1000); last = t; if (n++ < 40 && n % 5 === 0) haze(.15); const B = new Map();
        for (let i = T.length - 1; i >= 0; i--) {
          const q = T[i]; if (q.t > 0) { q.t -= dt; continue; } const s = Math.min(q.L - q.l, v * dt * (q.d ? .62 : 1) * (.7 + Math.random() * .6)); const x = q.x + Math.cos(q.a) * s, y = q.y + Math.sin(q.a) * s, w = Math.max(.35, q.w * (1 - q.l / q.L) ** .7), key = Math.ceil(w * 3); if (!B.has(key)) B.set(key, []); B.get(key).push(q.x, q.y, x, y); q.x = x; q.y = y; q.l += s; q.a += q.k * s;
          if (q.d < 2 && q.l > q.b && q.L - q.l > 5 && T.length < 5200) { q.b = q.l + (q.d ? 5 : 8) + Math.random() * 5; for (const z of [-1, 1]) T.push({ x, y, a: q.a + z * (.92 + Math.random() * .25), k: -z * .006, l: 0, b: 4 + Math.random() * 4, L: (q.L - q.l) * (.24 + .24 * Math.random()), w: w * .66, d: q.d + 1, t: 0 }); }
          if (q.l >= q.L - .5) T.splice(i, 1);
        }
        for (const [k, a] of B) { c.beginPath(); for (let i = 0; i < a.length; i += 4) { c.moveTo(a[i], a[i + 1]); c.lineTo(a[i + 2], a[i + 3]); } c.lineWidth = k / 3; c.strokeStyle = `rgba(240,251,255,${Math.min(.92, .42 + k * .06)})`; c.stroke(); }
        if (T.length) raf = requestAnimationFrame(f);
      }; raf = requestAnimationFrame(f);
    };
    const wipe = (e) => { if (!cv) return; const p = e.touches ? e.touches[0] : e, r = e.touches ? 25 : 32, q = c.createRadialGradient(p.clientX, p.clientY, r * .3, p.clientX, p.clientY, r); q.addColorStop(0, 'rgba(0,0,0,.85)'); q.addColorStop(1, 'rgba(0,0,0,0)'); c.globalCompositeOperation = 'destination-out'; c.fillStyle = q; c.fillRect(p.clientX - r, p.clientY - r, r * 2, r * 2); c.globalCompositeOperation = 'source-over'; };
    const melt = (done) => { cancelAnimationFrame(raf); const D = Array.from({ length: Math.min(70, W / 9) }, () => ({ x: Math.random() * W, y: Math.random() * H * .5 - H * .2, v: H * (.35 + Math.random() * .75), r: 3 + Math.random() * 9 })); let n = 0, last = performance.now(); const f = (t) => { const dt = Math.min(.05, (t - last) / 1000); last = t; c.globalCompositeOperation = 'destination-out'; c.fillStyle = `rgba(0,0,0,${.02 + n * .0016})`; c.fillRect(0, 0, W, H); c.fillStyle = 'rgba(0,0,0,.8)'; c.beginPath(); for (const d of D) { const y = d.y + d.v * dt; c.rect(d.x - d.r / 2, d.y, d.r, y - d.y + 2); c.moveTo(d.x + d.r, y); c.arc(d.x, y, d.r, 0, 6.3); d.y = y; } c.fill(); if (++n < 100) raf = requestAnimationFrame(f); else done(); }; raf = requestAnimationFrame(f); };
    const freeze = () => {
      if (thaw) return; setup(); doc.classList.add('frozen'); document.body.classList.add('chill'); btn.disabled = true; status.textContent = 'The whole page is frozen. Press Unfreeze all to wake it up.'; if (still.matches) { for (let i = 0; i < 8; i++) haze(.15); } else grow();
      addEventListener('pointermove', wipe, { passive: true }); addEventListener('touchmove', wipe, { passive: true });
      thaw = document.createElement('button'); thaw.type = 'button'; thaw.className = 'btn thaw'; thaw.textContent = 'Unfreeze all'; thaw.addEventListener('click', wake); document.body.append(thaw); thaw.focus({ preventScroll: true });
    };
    const wake = () => {
      if (!thaw) return; thaw.remove(); thaw = null; removeEventListener('pointermove', wipe); removeEventListener('touchmove', wipe); doc.classList.remove('frozen'); document.body.classList.remove('chill'); btn.disabled = false; status.textContent = 'Everything is awake again.'; btn.focus({ preventScroll: true }); const old = cv; const end = () => { old.remove(); if (cv === old) cv = null; }; if (still.matches) end(); else melt(end);
    };
    btn.addEventListener('click', freeze); addEventListener('keydown', (e) => { if (e.key === 'Escape' && thaw) wake(); }); addEventListener('resize', () => { if (cv && thaw && Math.abs(innerWidth - W) > 60) wake(); });
  }

  /* ---- contents of a guide page: close after a tap, say where you are ---- */
  const toc = $('.toc');
  if (toc && 'IntersectionObserver' in window) {
    const now = $('.now', toc), slim = matchMedia('(max-width:999px)'); toc.addEventListener('click', (e) => { if (e.target.closest('a') && slim.matches) toc.open = false; });
    const see = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) now.textContent = $('h2', e.target).textContent; }), { rootMargin: '-12% 0px -80% 0px' }); $$('.prose>section[id]').forEach((s) => see.observe(s));
  }

  /* ---- search in the guide ---- */
  const form = $('[data-find]');
  if (form) {
    const q = $('input', form), hits = $('[data-hits]'), list = $('[data-list]'), status = $('.find [data-status]'); let asked = null;
    const load = () => asked || (asked = new Promise((ok, no) => { if (window.SHELTER_GUIDE) return ok(window.SHELTER_GUIDE); const s = document.createElement('script'); s.src = $('script[src*="js/site.js"]').src.replace(/site\.js.*/, 'search-index.js'); s.onload = () => ok(window.SHELTER_GUIDE); s.onerror = no; document.head.append(s); }));
    const flat = (s) => s.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[’‘]/g, "'"); const html = (s) => s.replace(/[&<>]/g, (m) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' }[m]));
    const skip = new Set('a an the to of in on my i is it do how can with and or for me app apps what where when why does are be this that you your'.split(' '));
    const find = async () => {
      const raw = q.value.trim(); if (raw.length < 2) { hits.innerHTML = ''; list.hidden = false; status.textContent = ''; return; } const G = await load(); let w = flat(raw).split(/[^a-z0-9']+/).filter(Boolean); const k = w.filter((x) => x.length > 1 && !skip.has(x)); if (k.length) w = k; const stem = w.map((x) => (x.length > 4 ? x.replace(/(ing|es|ed|s)$/, '') : x));
      // words count from their start on, whole words and phrases more; a title or a heading weighs more than the text
      const re = stem.map((x) => { const q = '(^|[^a-z0-9])' + x.replace(/[^a-z0-9]/g, ''); return [new RegExp(q), new RegExp(q + '(s|es|ed|ing|e)?(?![a-z0-9])'), new RegExp(q, 'g')]; }), line = stem.join(' '), raws = w.join(' '), whole = flat(raw).replace(/[?!.]+$/, '');
      const res = G.s.map((s) => {
        const [t, l, a] = G.t[s.p], T = flat(t), A = flat(a), Hh = flat(s.h), B = flat(s.x); let v = 0, all = true, inT = true, inH = !!s.h;
        for (const [some, full, each] of re) {
          let z = 0; if (some.test(T)) z += full.test(T) ? 5 : 3; if (!full.test(T)) inT = false; if (some.test(A)) z += full.test(A) ? 3 : 1.5; if (some.test(Hh)) z += full.test(Hh) ? 7 : 3; if (!full.test(Hh)) inH = false;
          const n = (B.match(each) || []).length; if (n) z += 1.5 + Math.min(2, n * .4) + (full.test(B) ? 1 : 0); if (!z) all = false; v += z;
        }
        if (inT) v += s.h ? 3 : 10; if (inH) v += 7; if (stem.length > 1) for (const p of new Set([line, raws])) { if (Hh.includes(p)) v += 14; if (B.includes(p)) v += 13; if (A.includes(p)) v += 5; } if (whole !== raws && Hh.includes(whole)) v += 12; if (/What it is good for/.test(s.h)) v += 1;
        return { s, v: all ? v : v * .22, B, t };
      }).filter((r) => r.v > 2.2).sort((a, b) => b.v - a.v);
      const seen = {}, top = res.filter((r) => (seen[r.s.p] = (seen[r.s.p] || 0) + 1) < 3).slice(0, 10), any = new RegExp('(^|[^a-z0-9])((?:' + stem.map((x) => x.replace(/[^a-z0-9]/g, '')).filter(Boolean).join('|') + ')[a-z0-9]*)', 'gi');
      const mark = (t) => { let o = '', p = 0; t.replace(any, (m, before, word, k) => { o += html(t.slice(p, k + before.length)) + '<mark>' + html(word) + '</mark>'; p = k + m.length; return m; }); return o + html(t.slice(p)); };
      hits.innerHTML = top.map(({ s, B, t }) => { let i = B.indexOf(raws); if (i < 0) i = B.search(new RegExp(any.source, 'i')); if (i < 0) i = 0; const a = Math.max(0, s.x.lastIndexOf(' ', Math.max(0, i - 46))); return `<li><a href="${s.p}/${s.a ? '#' + s.a : ''}"><b>${html(t)}</b><small>${s.h ? `<em>${s.g ? html(s.g) + ' › ' : ''}${html(s.h)}</em> ` : ''}${a ? '… ' : ''}${mark(s.x.slice(a, a + 170).trim())} …</small></a></li>`; }).join('') || '<li><p>Nothing found. Try another word, or look through the floors below.</p></li>';
      list.hidden = top.length > 0; status.textContent = top.length ? top.length + ' places found' : 'Nothing found';
    };
    let tm; q.addEventListener('focus', () => load().catch(() => {}), { once: true }); q.addEventListener('input', () => { clearTimeout(tm); tm = setTimeout(find, 90); }); form.addEventListener('submit', (e) => { e.preventDefault(); find().then(() => { if (matchMedia('(pointer:coarse)').matches) q.blur(); else $('a', hits)?.focus(); }); });
    const h = new URLSearchParams(location.search).get('q'); if (h) { q.value = h; find(); }
  }
  run();
})();
