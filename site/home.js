/* 神人与入机 · 卷本
   翻页读（默认）：一屏一卷，左右键 / 滚轮 / 滑动 / 翻页条
   连续读：传统滚动，便于检索与打印
   无依赖；尊重 prefers-reduced-motion。 */
(() => {
  'use strict';

  const root = document.documentElement;
  const body = document.body;
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  const pages = [...document.querySelectorAll('.deck > .page')];
  const colo = document.getElementById('colophon');
  const views = colo ? pages.concat(colo) : pages.slice();
  const labels = pages.map((p) => p.dataset.label || p.id);
  if (colo) labels.push('题跋');

  let cur = -1;
  let mode = 'page';

  /* ---------- 顶栏 ---------- */
  const bar = document.getElementById('bar');
  const onScrollBar = () => {
    if (!bar || mode === 'page') return;
    bar.classList.toggle('solid', window.scrollY > 48);
  };
  addEventListener('scroll', onScrollBar, { passive: true });

  /* ---------- 渐显 ---------- */
  const reveal = (host) => {
    const items = host.querySelectorAll('.r:not(.in)');
    items.forEach((n, i) => {
      if (reduce) { n.classList.add('in'); return; }
      setTimeout(() => n.classList.add('in'), 90 + i * 55);
    });
  };

  /* 子页（无卷页结构）：只做普通渐显与顶栏，不接翻页逻辑 */
  if (!views.length) {
    mode = 'scroll';
    root.classList.remove('mode-page');
    root.classList.add('mode-scroll');
    const items = [...document.querySelectorAll('.r')];
    if (!('IntersectionObserver' in window) || reduce) {
      items.forEach((n) => n.classList.add('in'));
    } else {
      const io = new IntersectionObserver((entries) => {
        entries.forEach((e) => {
          if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target); }
        });
      }, { threshold: 0.1, rootMargin: '0px 0px -8% 0px' });
      items.forEach((n) => io.observe(n));
    }
    if (bar) bar.classList.toggle('solid', window.scrollY > 48);
    return;
  }

  /* ---------- 解牛刀路 ---------- */
  const knives = [...document.querySelectorAll('.knife')].map((path) => {
    const len = path.getTotalLength ? path.getTotalLength() : 0;
    if (len) {
      path.style.setProperty('--len', len.toFixed(1));
      path.style.setProperty('--p', 0);
    }
    return { path, len, host: path.closest('.page') || path.ownerSVGElement };
  }).filter((k) => k.len);

  const knifeIn = (view) => {
    knives.forEach((k) => {
      if (k.host !== view) return;
      k.path.style.setProperty('--p', 0);
      if (reduce) { k.path.style.setProperty('--p', 1); return; }
      requestAnimationFrame(() => requestAnimationFrame(() => {
        k.path.style.setProperty('--p', 1);
      }));
    });
  };

  /* 连续读时随滚动描出 */
  let ticking = false;
  const paintKnives = () => {
    ticking = false;
    if (mode === 'page') return;
    const vh = window.innerHeight;
    knives.forEach((k) => {
      if (reduce) { k.path.style.setProperty('--p', 1); return; }
      const r = k.host.getBoundingClientRect();
      const p = (vh * 1.02 - r.top) / (vh * 0.9);
      k.path.style.setProperty('--p', Math.max(0, Math.min(1, p)).toFixed(3));
    });
  };
  const kickKnives = () => {
    if (!ticking) { ticking = true; requestAnimationFrame(paintKnives); }
  };
  addEventListener('scroll', kickKnives, { passive: true });
  addEventListener('resize', kickKnives);

  /* ---------- 卷次 / 翻页 ---------- */
  const rail = document.getElementById('rail');
  const railLinks = rail ? [...rail.querySelectorAll('a')] : [];
  const prev = document.getElementById('prev');
  const next = document.getElementById('next');
  const pgLabel = document.getElementById('pg-label');
  const modeBtn = document.getElementById('mode-toggle');
  const modeLabel = document.getElementById('mode-label');

  const indexOfId = (id) => views.findIndex((v) => v.id === id);

  function paintRail(i) {
    railLinks.forEach((a) => {
      a.classList.toggle('on', a.getAttribute('href') === '#' + (views[i] && views[i].id));
    });
  }

  function updateUI() {
    if (pgLabel) pgLabel.textContent = labels[cur] || '';
    if (prev) prev.disabled = cur <= 0;
    if (next) next.disabled = cur >= views.length - 1;
    paintRail(cur);
    const v = views[cur];
    root.classList.toggle('on-dark', !!(v && v.classList.contains('page-dark')));
    root.classList.toggle('at-colo', !!(colo && v === colo));
    if (mode === 'page' && bar) bar.classList.add('solid');
  }

  function go(i, opts = {}) {
    if (!views.length) return;
    i = Math.max(0, Math.min(views.length - 1, i));
    if (i === cur && !opts.force) { updateUI(); return; }
    const prevCur = cur;
    cur = i;

    if (mode === 'page') {
      views.forEach((v, idx) => {
        const on = idx === i;
        v.classList.toggle('is-active', on);
        v.classList.toggle('is-before', idx < i);
        if (idx !== prevCur || opts.force) {
          try { v.inert = !on; } catch (e) {}
        }
        if (on) {
          v.scrollTop = 0;
          reveal(v);
          knifeIn(v);
        }
      });
      if (location.hash.slice(1) !== views[i].id) {
        try { history.replaceState(null, '', '#' + views[i].id); } catch (e) {}
      }
    }

    updateUI();
    if (opts.focus) views[i].setAttribute('tabindex', '-1');
  }

  const idFromHash = () => {
    const h = location.hash.replace(/^#/, '');
    if (!h) return 0;
    if (h.indexOf('room=') === 0) return Math.max(0, indexOfId('guan'));
    const i = indexOfId(h);
    return i < 0 ? 0 : i;
  };

  function nextPage() { if (cur < views.length - 1) go(cur + 1); }
  function prevPage() { if (cur > 0) go(cur - 1); }

  if (prev) prev.addEventListener('click', prevPage);
  if (next) next.addEventListener('click', nextPage);

  const goLinks = document.querySelectorAll('a[data-go]');
  goLinks.forEach((a) => {
    a.addEventListener('click', (e) => {
      const id = a.getAttribute('data-go');
      const i = indexOfId(id);
      if (i < 0) return;
      if (mode === 'page') {
        e.preventDefault();
        go(i, { focus: true });
      } else {
        // 连续读：交给原生锚点，仅确保顶栏不遮挡
        const t = document.getElementById(id);
        if (t) {
          e.preventDefault();
          const y = t.getBoundingClientRect().top + window.scrollY - 72;
          window.scrollTo({ top: y, behavior: reduce ? 'auto' : 'smooth' });
        }
      }
    });
  });

  /* ---------- 键盘 ---------- */
  addEventListener('keydown', (e) => {
    if (mode !== 'page') return;
    if (e.metaKey || e.ctrlKey || e.altKey) return;
    const t = e.target;
    if (t && (t.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName))) return;
    switch (e.key) {
      case 'ArrowRight':
      case 'PageDown':
        e.preventDefault(); nextPage(); break;
      case 'ArrowLeft':
      case 'PageUp':
        e.preventDefault(); prevPage(); break;
      case 'Home':
        e.preventDefault(); go(0); break;
      case 'End':
        e.preventDefault(); go(views.length - 1); break;
      case ' ':
        // 空格：页内还能滚就先滚，到底再翻
        {
          const v = views[cur];
          if (!v) break;
          const atBottom = v.scrollTop + v.clientHeight >= v.scrollHeight - 2;
          if (e.shiftKey || atBottom) { e.preventDefault(); nextPage(); }
        }
        break;
      default: break;
    }
  });

  /* ---------- 滚轮翻页（页内滚到底才翻） ---------- */
  let wheelAcc = 0;
  let wheelAt = 0;
  let lockUntil = 0;
  addEventListener('wheel', (e) => {
    if (mode !== 'page' || e.ctrlKey) return;
    const v = views[cur];
    if (!v) return;
    const now = Date.now();
    if (now < lockUntil) { e.preventDefault(); return; }
    if (now - wheelAt > 320) wheelAcc = 0;
    wheelAt = now;

    const d = e.deltaY;
    if (!d) return;
    const atBottom = v.scrollTop + v.clientHeight >= v.scrollHeight - 2;
    const atTop = v.scrollTop <= 2;
    if ((d > 0 && !atBottom) || (d < 0 && !atTop)) return; // 让页面自己滚

    e.preventDefault();
    wheelAcc += d;
    if (Math.abs(wheelAcc) < 46) return;
    const dir = wheelAcc > 0 ? 1 : -1;
    wheelAcc = 0;
    lockUntil = now + 760;
    if (dir > 0) nextPage(); else prevPage();
  }, { passive: false });

  /* ---------- 触屏上下滑 ---------- */
  let tY = 0;
  let tT = 0;
  addEventListener('touchstart', (e) => {
    if (mode !== 'page' || e.touches.length !== 1) return;
    tY = e.touches[0].clientY;
    tT = Date.now();
  }, { passive: true });
  addEventListener('touchend', (e) => {
    if (mode !== 'page' || !e.changedTouches.length) return;
    const dy = tY - e.changedTouches[0].clientY;
    if (Math.abs(dy) < 64 || Date.now() - tT > 800) return;
    const v = views[cur];
    if (!v) return;
    const atBottom = v.scrollTop + v.clientHeight >= v.scrollHeight - 2;
    const atTop = v.scrollTop <= 2;
    if (dy > 0 && atBottom) nextPage();
    else if (dy < 0 && atTop) prevPage();
  }, { passive: true });

  /* ---------- 连续读 / 翻页读 ---------- */
  function setMode(m, silent) {
    mode = m;
    const isPage = m === 'page';
    root.classList.toggle('mode-page', isPage);
    root.classList.toggle('mode-scroll', !isPage);
    if (modeBtn) modeBtn.setAttribute('aria-pressed', String(!isPage));
    if (modeLabel) modeLabel.textContent = isPage ? '连续读' : '翻页读';
    try { localStorage.setItem('juan-mode', m); } catch (e) {}

    if (isPage) {
      views.forEach((v) => {
        v.classList.remove('is-active', 'is-before');
        try { v.inert = false; } catch (e) {}
      });
      const target = silent ? idFromHash() : Math.max(0, cur);
      go(target, { force: true });
    } else {
      const v = views[Math.max(0, cur)];
      views.forEach((x) => {
        x.classList.remove('is-active', 'is-before');
        try { x.inert = false; } catch (e) {}
      });
      if (v) {
        const y = v.getBoundingClientRect().top + window.scrollY;
        window.scrollTo({ top: Math.max(0, y - 68), behavior: 'auto' });
      }
      if (bar) bar.classList.toggle('solid', window.scrollY > 48);
    }
  }

  if (modeBtn) {
    modeBtn.addEventListener('click', () => {
      setMode(mode === 'page' ? 'scroll' : 'page');
    });
  }

  /* ---------- 连续读：卷次高亮 ---------- */
  if (rail && 'IntersectionObserver' in window) {
    const watch = new IntersectionObserver((entries) => {
      if (mode === 'page') return;
      entries.forEach((e) => {
        if (!e.isIntersecting) return;
        railLinks.forEach((a) =>
          a.classList.toggle('on', a.getAttribute('href') === '#' + e.target.id));
      });
    }, { threshold: 0.01, rootMargin: '-45% 0px -50% 0px' });
    pages.forEach((p) => watch.observe(p));
  }

  /* ---------- 启动 ---------- */
  let saved = null;
  try { saved = localStorage.getItem('juan-mode'); } catch (e) {}
  if (saved === 'scroll') {
    setMode('scroll', true);
  } else {
    setMode('page', true);
  }
  addEventListener('hashchange', () => {
    const i = idFromHash();
    if (mode === 'page' && i !== cur) go(i);
  });

  // 打印或切到连续读时，补齐未触发的渐显
  addEventListener('beforeprint', () => {
    document.querySelectorAll('.r').forEach((n) => n.classList.add('in'));
    knives.forEach((k) => k.path.style.setProperty('--p', 1));
  });
})();
