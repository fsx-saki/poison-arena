/* 神人与入机 · 观战与角色表（无依赖）
 * 只在有对应 DOM 的页面上工作：卷首有观战窗，子页有角色表。
 */
(() => {
  'use strict';

  const API = new URL('api/rooms', location.href).toString();
  const STATE = ['等待中', '选人中', '倒计时', '进行中', '结算'];
  const MODE = ['毒圈乱斗', '无限复活', '训练营', '据点争夺'];

  const ROLES = [
    ['步枪手', '连射', '压制', '按住连射，五连发扫射'],
    ['狙击手', '单发', '贯穿', '一发穿三人，最远射程'],
    ['霰弹手', '单发', '双管', '六颗弹丸，把人轰退'],
    ['榴弹手', '投掷', '三连炮', '落点可控，爆炸半径 110'],
    ['火焰法师', '起手', '火墙', '落点留火场，持续烧'],
    ['奶蛙', '蓄力', '回春', '推冲击波，回血并推开人'],
    ['老牧师', '单体', '审判', '圣光叠印记，三层引爆'],
    ['酱板鸭', '投掷', '鸭油', '留一滩酱，踩上去走不动'],
    ['蒜鸟', '连发', '蒜雾', '缴械蒜头，让人开不了枪'],
    ['大狗叫', '扇形', '狂吠', '连中三声，下一声更狠'],
    ['哈基米', '贴脸', '炸毛冲', '冲进去炸毛，撞人后弹'],
    ['叮咚鸡', '并排', '长鸣', '大范围照出草丛里的人'],
    ['坤坤', '弹跳', '花式运球', '篮球撞墙反弹两次'],
    ['咕咕嘎嘎', '滑铲', '连滑', '两段滑铲，撞到就减速'],
    ['大肥鱼', '近战', '跃水', '蓄力咸鱼斩，泡水攒临时血'],
  ];

  const $ = (id) => document.getElementById(id);

  /* ---------- 版本徽标 ---------- */
  const verBadge = $('ver-badge');
  if (verBadge) {
    fetch('https://api.github.com/repos/fsx-saki/poison-arena/releases/latest', { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : null))
      .then((j) => { if (j && j.tag_name) verBadge.textContent = j.tag_name + ' · Android 5.0+'; })
      .catch(() => {});
  }

  /* ---------- 角色表 ---------- */
  const rolesBox = $('roles-list');
  if (rolesBox) {
    const frag = document.createDocumentFragment();
    ROLES.forEach(([name, tag, skill, desc]) => {
      const li = document.createElement('li');
      li.innerHTML =
        `<div class="r-top"><span class="r-name">${name}</span><span class="r-tag">${tag}</span></div>` +
        `<div class="r-skill">${skill}</div><div class="r-desc">${desc}</div>`;
      frag.appendChild(li);
    });
    rolesBox.appendChild(frag);
  }

  /* ---------- 观战门：没有画布就到此为止 ---------- */
  const canvas = $('map');
  if (!canvas || !canvas.getContext) return;

  const el = {
    canvas,
    pill: $('live-pill'), liveText: $('live-text'),
    tabs: $('room-tabs'), name: $('room-name'), meta: $('room-meta'),
    empty: $('canvas-empty'), idle: document.querySelector('.stage-idle'),
    hudState: $('hud-state'), hudZone: $('hud-zone'),
    boardMode: $('board-mode'), score: $('score'),
    boardTime: $('board-time'), boardNote: $('board-note'),
    factRooms: $('fact-rooms'), factPlayers: $('fact-players'), factViewers: $('fact-viewers'),
  };
  const ctx = canvas.getContext('2d');

  let rooms = [];
  let selected = null;
  let ws = null;
  let retry = null;
  let mapCache = { ver: -1, bytes: null };
  let lastData = null;

  const setText = (node, s) => { if (node) node.textContent = s; };

  async function poll() {
    try {
      const r = await fetch(API, { cache: 'no-store' });
      const j = await r.json();
      rooms = Array.isArray(j.rooms) ? j.rooms : [];
      setPill(true, '在线');
    } catch (e) {
      setPill(false, '连不上服务器');
    }
    renderTabs();
    updateFacts();

    if (!rooms.length) {
      selected = null;
      showEmpty('现在没有开着的房间');
      setPill(false, '服务未开房');
      closeWs();
      return;
    }
    if (!selected || !rooms.some((r) => r.id === selected)) {
      const want = new URLSearchParams(location.hash.replace(/^#/, '')).get('room');
      const live = rooms.find((r) => r.id === want)
        || rooms.find((r) => r.state === 3) || rooms[0];
      select(live.id);
    } else {
      const r = rooms.find((x) => x.id === selected);
      if (r) renderMeta(r);
    }
  }

  function setPill(on, text) {
    if (el.pill) {
      el.pill.classList.toggle('on', !!on);
      el.pill.classList.toggle('off', !on);
    }
    setText(el.liveText, text);
  }

  function updateFacts() {
    const players = rooms.reduce((n, r) => n + (r.players | 0), 0);
    const viewers = rooms.reduce((n, r) => n + (r.spectators | 0), 0);
    setText(el.factRooms, rooms.length || '0');
    setText(el.factPlayers, players || '0');
    setText(el.factViewers, viewers || '0');
  }

  let tabsSig = '';
  function renderTabs() {
    if (!el.tabs) return;
    const sig = rooms.map((r) => r.id + '|' + r.name + '|' + r.state).join(',');
    if (sig === tabsSig) return;      // 没变化就别动 DOM
    tabsSig = sig;
    el.tabs.innerHTML = '';
    rooms.forEach((r) => {
      const b = document.createElement('button');
      b.type = 'button';
      b.textContent = r.name + (r.state === 3 ? ' · 进行中' : '');
      b.setAttribute('role', 'tab');
      b.setAttribute('aria-selected', String(r.id === selected));
      b.addEventListener('click', () => select(r.id));
      el.tabs.appendChild(b);
    });
  }

  function renderMeta(r) {
    setText(el.name, r.name || r.id);
    const bits = [MODE[r.mode] || '对局', STATE[r.state] || '', `${r.players} 人`];
    if (r.humans) bits.push(`真人 ${r.humans}`);
    setText(el.meta, bits.filter(Boolean).join(' · '));
    setText(el.boardMode, MODE[r.mode] || '');
  }

  function select(id) {
    if (selected === id && ws && ws.readyState <= 1) return;
    selected = id;
    if (history.replaceState && location.hash !== '#room=' + id) {
      history.replaceState(null, '', '#room=' + id);
    }
    const r = rooms.find((x) => x.id === id);
    if (r) renderMeta(r);
    renderTabs();
    closeWs();
    clearStage('正在连接…');
    if (r) connect(id);
  }

  function wsUrl(roomId) {
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${proto}//${location.host}/arena/ws?room=${encodeURIComponent(roomId)}&mode=spec`;
  }

  function closeWs() {
    if (retry) { clearTimeout(retry); retry = null; }
    if (ws) { try { ws.close(); } catch (e) {} ws = null; }
  }

  function clearStage(msg) {
    lastData = null;
    mapCache = { ver: -1, bytes: null };
    const { dpr, size } = fitCanvas();
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, size, size);
    ctx.fillStyle = '#0B1112';
    ctx.fillRect(0, 0, size, size);
    setText(el.hudState, '—');
    setText(el.hudZone, '—');
    showEmpty(msg || '正在连接…');
  }

  function connect(roomId) {
    let opened = false;
    let sock = null;
    try { sock = new WebSocket(wsUrl(roomId)); } catch (e) { return; }
    ws = sock;
    sock.onopen = () => { opened = true; showEmpty(null); };
    sock.onmessage = (ev) => {
      if (ws !== sock) return;                 // 已经被切走的旧连接
      if (typeof ev.data !== 'string') return;
      let j;
      try { j = JSON.parse(ev.data); } catch (e) { return; }
      if (j.error) { showEmpty('房间连不上'); return; }
      if (j.room && selected && j.room !== selected) return;   // 别的房间的帧一律丢掉
      if (j.map) {
        const bin = atob(j.map);
        const arr = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
        mapCache = { ver: j.mv, bytes: arr };
      }
      lastData = j;
      showEmpty(null);
      draw(j);
      renderBoard(j);
    };
    sock.onclose = () => {
      if (ws !== sock) return;          // 已经被新连接替换掉的旧 socket，别动
      ws = null;
      if (selected === roomId) {
        setPill(false, opened ? '观战断开，重连中' : '连接失败');
        retry = setTimeout(() => { if (selected === roomId && !ws) connect(roomId); }, 2500);
      }
    };
    sock.onerror = () => {};
  }

  function showEmpty(msg) {
    if (!el.empty) return;
    if (msg) { el.empty.hidden = false; el.empty.textContent = msg; if (el.idle) el.idle.hidden = false; }
    else el.empty.hidden = true;
  }

  /* ---------- 画布 ---------- */
  function fitCanvas() {
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    // 用 offsetWidth：getBoundingClientRect 会被翻页/缩放的 transform 影响，
    // 动画期间宽度一直变，画布就会跟着重建 = 闪
    const size = Math.max(120, Math.round(canvas.offsetWidth || 420));
    if (canvas.width !== Math.round(size * dpr)) {
      canvas.width = Math.round(size * dpr);
      canvas.height = Math.round(size * dpr);
    }
    return { dpr, size };
  }

  /* 地图只画一次到离屏画布，之后每帧 drawImage —— 48×48 逐格填 10 Hz 太重 */
  const mapLayer = document.createElement('canvas');
  let mapLayerKey = '';

  function paintMap(bytes, W, H, T, size, tag) {
    const key = tag + ':' + size + ':' + W + 'x' + H;
    if (mapLayerKey === key) return;
    mapLayerKey = key;
    mapLayer.width = size;
    mapLayer.height = size;
    const mc = mapLayer.getContext('2d');
    mc.clearRect(0, 0, size, size);
    const world = W * T;
    const cell = T * (size / world);
    for (let ty = 0; ty < H; ty++) {
      for (let tx = 0; tx < W; tx++) {
        const t = bytes[ty * W + tx];
        if (t === 0) continue;
        mc.fillStyle = t === 1 ? '#1B3323' : t === 2 ? '#153546' : '#2E3A3E';
        mc.fillRect(tx * cell, ty * cell, cell + 0.6, cell + 0.6);
      }
    }
  }

  function draw(j) {
    if (el.idle) el.idle.hidden = true;
    const { dpr, size } = fitCanvas();
    const W = j.mw || 48, H = j.mh || 48, T = j.ts || 64;
    const world = W * T;
    const k = size / world;

    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, size, size);
    ctx.fillStyle = '#0B1112';
    ctx.fillRect(0, 0, size, size);

    const bytes = mapCache.bytes;
    if (bytes && mapCache.ver === j.mv) {
      paintMap(bytes, W, H, T, size, (j.room || '') + '|' + j.mv);
      ctx.drawImage(mapLayer, 0, 0);
    }

    const sx = (x) => (x + world / 2) * k;
    const sy = (y) => (y + world / 2) * k;

    // 毒圈：zx/zy/zr 是据点坐标，毒圈用 cx/cy/r
    if (j.mode === 0 && j.st >= 2 && (j.r || 0) > 0) {
      const px = sx(j.cx || 0), py = sy(j.cy || 0);
      const pr = Math.max(2, (j.r || 0) * k);
      ctx.save();
      ctx.beginPath();
      ctx.rect(0, 0, size, size);
      ctx.arc(px, py, pr, 0, Math.PI * 2, true);
      ctx.fillStyle = 'rgba(74,45,80,.5)';
      ctx.fill();
      ctx.restore();
      ctx.beginPath();
      ctx.arc(px, py, pr, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(214,120,126,.6)';
      ctx.lineWidth = Math.max(1.2, 2.4 * k);
      ctx.stroke();
    }

    if (j.mode === 3) {
      const px = sx(j.zx || 0), py = sy(j.zy || 0);
      const pr = Math.max(2, (j.zr || 0) * k);
      ctx.beginPath();
      ctx.arc(px, py, pr, 0, Math.PI * 2);
      ctx.fillStyle = 'rgba(159,191,199,.10)';
      ctx.fill();
      ctx.strokeStyle = 'rgba(159,191,199,.6)';
      ctx.lineWidth = Math.max(1.2, 2.4 * k);
      ctx.stroke();
    }

    const showP = j.st >= 2;   // 大厅/选人阶段还没落点
    const players = showP && Array.isArray(j.p) ? j.p.slice() : [];
    players.sort((a, b) => (a.a === b.a ? b.k - a.k : b.a - a.a));
    const label = size > 360;

    players.forEach((p) => {
      const x = sx(p.x), y = sy(p.y);
      const col = '#' + (p.c >>> 0).toString(16).padStart(6, '0');
      const r = Math.max(3, 26 * k * 1.1);

      if (!p.a) {
        ctx.globalAlpha = 0.3;
        ctx.beginPath();
        ctx.arc(x, y, r * 0.8, 0, Math.PI * 2);
        ctx.fillStyle = '#5E6A6A';
        ctx.fill();
        ctx.globalAlpha = 1;
        return;
      }

      ctx.beginPath();
      ctx.arc(x, y, r + 2.4, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(231,226,211,.16)';
      ctx.lineWidth = 1.6;
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(x, y, r + 2.4, -Math.PI / 2,
        -Math.PI / 2 + Math.PI * 2 * Math.max(0, Math.min(1, p.h / 100)));
      ctx.strokeStyle = p.h > 50 ? '#7FCBA8' : p.h > 22 ? '#D9B36C' : '#D0715F';
      ctx.lineWidth = 1.6;
      ctx.stroke();

      ctx.beginPath();
      ctx.arc(x, y, r, 0, Math.PI * 2);
      ctx.fillStyle = col;
      ctx.fill();
      if (p.b) {
        ctx.beginPath();
        ctx.arc(x, y, r * 0.44, 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(11,17,18,.75)';
        ctx.fill();
      }

      if (label) {
        ctx.font = '500 10.5px "Song Yuan","Noto Serif SC",serif';
        ctx.textAlign = 'center';
        ctx.fillStyle = 'rgba(0,0,0,.6)';
        ctx.fillText(p.n, x + 0.6, y - r - 6.6);
        ctx.fillStyle = '#E4DFD1';
        ctx.fillText(p.n, x, y - r - 7);
      }
    });

    if (!showP) showEmpty(j.st === 0 ? '房间在等人，真人准备后开局' : '正在选角色');
    setText(el.hudState, `${STATE[j.st] || '—'}${j.cd ? ' · ' + j.cd + 's' : ''}`);
    let zoneTxt;
    if (j.mode === 3) {
      let top = 0, who = '';
      (Array.isArray(j.p) ? j.p : []).forEach((p) => {
        if ((p.s || 0) > top) { top = p.s; who = p.n; }
      });
      zoneTxt = top > 0 ? `据点最高 ${top} 分 · ${who}` : '据点 0 分';
    }
    else if (j.mode === 0 && j.st === 3) zoneTxt = j.ph === 1 ? `毒圈收缩中 ${j.pl}s` : `下一圈 ${j.pl}s`;
    else zoneTxt = MODE[j.mode] || '';
    setText(el.hudZone, zoneTxt);
  }

  /* ---------- 战况 ---------- */
  const boardNodes = new Map();     // 玩家 id -> 复用的行节点

  function boardRow(id) {
    let it = boardNodes.get(id);
    if (it) return it;
    const li = document.createElement('li');
    li.innerHTML =
      '<span class="rk"></span>' +
      '<span class="who"><span class="nm"><i></i><span class="t"></span><em> · 机</em></span>' +
      '<span class="bar"><b></b></span></span><span class="k"></span>';
    it = {
      li,
      rk: li.querySelector('.rk'),
      dot: li.querySelector('.nm i'),
      name: li.querySelector('.nm .t'),
      bot: li.querySelector('.nm em'),
      bar: li.querySelector('.bar b'),
      kill: li.querySelector('.k'),
      sig: '',
    };
    boardNodes.set(id, it);
    return it;
  }

  function renderBoard(j) {
    if (!el.score) return;
    const cap = j.mode === 3;
    const players = (Array.isArray(j.p) ? j.p.slice() : [])
      .sort(cap ? (a, b) => (b.s - a.s) || (b.k - a.k) : (a, b) => (b.k - a.k) || (b.h - a.h));
    const alive = new Set();
    players.forEach((p, i) => {
      alive.add(p.i);
      const it = boardRow(p.i);
      const col = '#' + (p.c >>> 0).toString(16).padStart(6, '0');
      const sig = col + '|' + p.n + '|' + (p.b ? 1 : 0);
      if (sig !== it.sig) {
        it.sig = sig;
        it.dot.style.background = col;
        it.name.textContent = p.n;
        it.bot.hidden = !p.b;
      }
      it.rk.textContent = String(i + 1);
      it.kill.textContent = cap ? (p.s || 0) + ' 分' : p.k + ' 杀';
      it.bar.style.width = Math.max(0, Math.min(100, p.h)) + '%';
      it.li.classList.toggle('dead', !p.a);
      if (el.score.children[i] !== it.li) el.score.insertBefore(it.li, el.score.children[i] || null);
    });
    for (const [id, it] of boardNodes) {
      if (!alive.has(id)) { it.li.remove(); boardNodes.delete(id); }
    }
    setText(el.boardTime, j.st === 3 ? `已进行 ${j.t}s` : (STATE[j.st] || ''));
    setText(el.boardNote, cap ? '据点分排行 · 先到 60' : '按击杀排序');
  }

  function escapeHtml(s) {
    return String(s || '').replace(/[&<>"']/g, (c) =>
      ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  }

  canvas.addEventListener('pointerdown', () => {
    if (selected && !ws) connect(selected);
  });
  addEventListener('resize', () => { if (lastData) draw(lastData); });

  poll();
  setInterval(poll, 3000);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) poll();
  });
})();
