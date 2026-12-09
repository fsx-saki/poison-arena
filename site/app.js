/* 神人vs入机 · 官网脚本：房间列表 + 观战画布（无依赖） */
(() => {
  'use strict';

  // 站点挂在 /arena/ 下，相对路径必须基于当前地址解析，否则会变成 /arena/arena/api/rooms
  const API = new URL('api/rooms', location.href).toString();
  const STATE = ['等待中', '选人中', '倒计时', '进行中', '结算'];
  const MODE = ['毒圈乱斗', '无限复活', '训练营', '据点争夺'];
  const TILE_NAME = ['地面', '草丛', '水域', '障碍'];

  // 角色表（与 App 里的 Skills 注册表一致：名字 / 定位 / 主动技能 / 一句话）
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
  const el = {
    pill: $('live-pill'), liveText: $('live-text'),
    tabs: $('room-tabs'), name: $('room-name'), meta: $('room-meta'),
    canvas: $('map'), empty: $('canvas-empty'),
    hudState: $('hud-state'), hudZone: $('hud-zone'),
    boardMode: $('board-mode'), score: $('score'),
    boardTime: $('board-time'), boardNote: $('board-note'),
    factRooms: $('fact-rooms'), factPlayers: $('fact-players'), factViewers: $('fact-viewers'),
    verBadge: $('ver-badge'),
  };

  /* ---------- 版本徽标：拿 GitHub 最新 release，失败就用静态文案 ---------- */
  (function loadVersion() {
    if (!el.verBadge || !window.fetch) return;
    fetch('https://api.github.com/repos/fsx-saki/poison-arena/releases/latest', { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : null))
      .then((j) => { if (j && j.tag_name) el.verBadge.textContent = j.tag_name + ' · Android 5.0+'; })
      .catch(() => {});
  })();

  /* ---------- 角色列表 ---------- */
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

  /* ---------- 房间列表 ---------- */
  let rooms = [];
  let selected = null;
  let pollTimer = null;

  async function poll() {
    try {
      const r = await fetch(API, { cache: 'no-store' });
      const j = await r.json();
      rooms = Array.isArray(j.rooms) ? j.rooms : [];
      setOnline(true);
    } catch (e) {
      setOnline(false);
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
      // 支持 /arena/#room=arena2 这种直接指定房间的链接（方便分享某个房间）
      const want = new URLSearchParams(location.hash.replace(/^#/, '')).get('room');
      const live = rooms.find((r) => r.id === want)
        || rooms.find((r) => r.state === 3) || rooms[0];
      select(live.id);
    } else {
      const r = rooms.find((x) => x.id === selected);
      if (r) renderMeta(r);
    }
  }

  function setOnline(ok) {
    setPill(ok, ok ? '在线' : '连不上服务器');
  }

  function setPill(on, text) {
    el.pill.classList.toggle('on', !!on);
    el.pill.classList.toggle('off', !on);
    el.liveText.textContent = text;
  }

  function updateFacts() {
    const players = rooms.reduce((n, r) => n + (r.players | 0), 0);
    const viewers = rooms.reduce((n, r) => n + (r.spectators | 0), 0);
    el.factRooms.textContent = rooms.length || '0';
    el.factPlayers.textContent = players || '0';
    el.factViewers.textContent = viewers || '0';
  }

  function renderTabs() {
    if (!el.tabs) return;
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
    el.name.textContent = r.name || r.id;
    const bits = [MODE[r.mode] || '对局', STATE[r.state] || '', `${r.players} 人`];
    if (r.humans) bits.push(`真人 ${r.humans}`);
    el.meta.textContent = bits.filter(Boolean).join(' · ');
    el.boardMode.textContent = MODE[r.mode] || '';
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
    if (r && (r.state === 3 || r.state === 2)) connect(id);
    else if (r) {
      // 等待中的房间也连上，开局时画面会自己动起来
      connect(id);
    }
  }

  /* ---------- 观战 WebSocket ---------- */
  let ws = null;
  let retry = null;
  let mapCache = { ver: -1, bytes: null };
  let lastData = null;

  function wsUrl(roomId) {
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${proto}//${location.host}/arena/ws?room=${encodeURIComponent(roomId)}&mode=spec`;
  }

  function closeWs() {
    if (retry) { clearTimeout(retry); retry = null; }
    if (ws) { try { ws.close(); } catch (e) {} ws = null; }
  }

  function connect(roomId) {
    let opened = false;
    try { ws = new WebSocket(wsUrl(roomId)); } catch (e) { return; }
    ws.onopen = () => { opened = true; showEmpty(null); };
    ws.onmessage = (ev) => {
      if (typeof ev.data !== 'string') return;
      let j;
      try { j = JSON.parse(ev.data); } catch (e) { return; }
      if (j.error) { showEmpty('房间连不上'); return; }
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
    ws.onclose = () => {
      ws = null;
      if (selected === roomId) {
        setPill(false, opened ? '观战断开，重连中' : '连接失败');
        retry = setTimeout(() => { if (selected === roomId) connect(roomId); }, 2500);
      }
    };
    ws.onerror = () => {};
  }

  function showEmpty(msg) {
    if (!el.empty) return;
    if (msg) { el.empty.hidden = false; el.empty.textContent = msg; }
    else el.empty.hidden = true;
  }

  /* ---------- 画布 ---------- */
  const ctx = el.canvas.getContext('2d');

  function fitCanvas() {
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    const box = el.canvas.parentElement.getBoundingClientRect();
    const size = Math.max(240, Math.round(Math.min(box.width, box.height) - 12));
    if (el.canvas.width !== Math.round(size * dpr)) {
      el.canvas.width = Math.round(size * dpr);
      el.canvas.height = Math.round(size * dpr);
    }
    el.canvas.style.width = size + 'px';
    el.canvas.style.height = size + 'px';
    return { dpr, size };
  }

  function draw(j) {
    const { dpr, size } = fitCanvas();
    const W = j.mw || 48, H = j.mh || 48, T = j.ts || 64;
    const world = W * T;
    const k = size / world;

    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, size, size);
    ctx.fillStyle = '#0B1016';
    ctx.fillRect(0, 0, size, size);

    // 地图
    const bytes = mapCache.bytes;
    if (bytes && mapCache.ver === j.mv) {
      const cell = T * k;
      for (let ty = 0; ty < H; ty++) {
        for (let tx = 0; tx < W; tx++) {
          const t = bytes[ty * W + tx];
          if (t === 0) continue;
          ctx.fillStyle = t === 1 ? '#16311F' : t === 2 ? '#123246' : '#2B3543';
          ctx.fillRect(tx * cell, ty * cell, cell + 0.6, cell + 0.6);
        }
      }
    }

    const cx = (x) => (x + world / 2) * k;
    const cy = (y) => (y + world / 2) * k;

    // 毒圈（毒圈模式）：圈外压暗 + 粉紫色圈边，和手机端 drawPoison 一致
    // 注意 zx/zy/zr 是「据点」专用坐标，毒圈用的是 cx/cy/r，两套别混用
    if (j.mode === 0 && j.st >= 2 && (j.r || 0) > 0) {
      const px = cx(j.cx || 0), py = cy(j.cy || 0);
      const pr = Math.max(2, (j.r || 0) * k);
      ctx.save();
      ctx.beginPath();
      ctx.rect(0, 0, size, size);
      ctx.arc(px, py, pr, 0, Math.PI * 2, true);
      ctx.fillStyle = 'rgba(74,27,92,.62)';
      ctx.fill();
      ctx.fillStyle = 'rgba(0,0,0,.25)';
      ctx.fill();
      ctx.restore();
      ctx.beginPath();
      ctx.arc(px, py, pr, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(255,77,109,.62)';
      ctx.lineWidth = Math.max(1.5, 3 * k);
      ctx.stroke();
    }

    // 据点圈（据点模式）：中心蓝圈 + 比分
    if (j.mode === 3) {
      const px = cx(j.zx || 0), py = cy(j.zy || 0);
      const pr = Math.max(2, (j.zr || 0) * k);
      ctx.beginPath();
      ctx.arc(px, py, pr, 0, Math.PI * 2);
      ctx.fillStyle = 'rgba(79,216,255,.13)';
      ctx.fill();
      ctx.strokeStyle = 'rgba(79,216,255,.67)';
      ctx.lineWidth = Math.max(1.5, 3 * k);
      ctx.stroke();
    }

    // 玩家
    // 大厅/选人阶段玩家还没落点，全堆在原点，没必要画
    const showP = j.st >= 2;
    const players = showP && Array.isArray(j.p) ? j.p.slice() : [];
    players.sort((a, b) => (a.a === b.a ? b.k - a.k : b.a - a.a));
    const label = size > 380;

    players.forEach((p) => {
      const x = cx(p.x), y = cy(p.y);
      const col = '#' + (p.c >>> 0).toString(16).padStart(6, '0');
      const r = Math.max(3.2, 26 * k * 1.15);   // 和手机端 PLAYER_R=26 对齐

      if (!p.a) {
        ctx.globalAlpha = 0.32;
        ctx.beginPath();
        ctx.arc(x, y, r * 0.8, 0, Math.PI * 2);
        ctx.fillStyle = '#5A6673';
        ctx.fill();
        ctx.globalAlpha = 1;
        return;
      }

      // 血量环
      ctx.beginPath();
      ctx.arc(x, y, r + 2.6, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(255,255,255,.14)';
      ctx.lineWidth = 2;
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(x, y, r + 2.6, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * Math.max(0, Math.min(1, p.h / 100)));
      ctx.strokeStyle = p.h > 50 ? '#3DDC84' : p.h > 22 ? '#FFC857' : '#FF6B6B';
      ctx.lineWidth = 2;
      ctx.stroke();

      ctx.beginPath();
      ctx.arc(x, y, r, 0, Math.PI * 2);
      ctx.fillStyle = col;
      ctx.fill();
      if (p.b) {   // 机器人：空心
        ctx.beginPath();
        ctx.arc(x, y, r * 0.45, 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(10,13,17,.75)';
        ctx.fill();
      }

      if (label) {
        ctx.font = '600 10.5px Inter,"Noto Sans SC",system-ui,sans-serif';
        ctx.textAlign = 'center';
        ctx.fillStyle = 'rgba(0,0,0,.55)';
        ctx.fillText(p.n, x + 0.6, y - r - 6.5);
        ctx.fillStyle = '#DCE5EE';
        ctx.fillText(p.n, x, y - r - 7);
      }
    });

    if (!showP) showEmpty(j.st === 0 ? '房间在等人，真人准备后开局' : '正在选角色');
    el.hudState.textContent = `${STATE[j.st] || '—'}${j.cd ? ' · ' + j.cd + 's' : ''}`;
    let zoneTxt;
    if (j.mode === 3) zoneTxt = `据点 ${j.sa} : ${j.sb}`;
    else if (j.mode === 0 && j.st === 3) zoneTxt = j.ph === 1 ? `毒圈收缩中 ${j.pl}s` : `下一圈 ${j.pl}s`;
    else zoneTxt = MODE[j.mode] || '';
    el.hudZone.textContent = zoneTxt;
  }

  /* ---------- 战况 ---------- */
  function renderBoard(j) {
    const players = (Array.isArray(j.p) ? j.p.slice() : [])
      .sort((a, b) => (b.k - a.k) || (b.h - a.h));
    const frag = document.createDocumentFragment();
    players.forEach((p, i) => {
      const li = document.createElement('li');
      if (!p.a) li.className = 'dead';
      const col = '#' + (p.c >>> 0).toString(16).padStart(6, '0');
      li.innerHTML =
        `<span class="rk">${i + 1}</span>` +
        `<span class="who"><span class="nm"><i style="background:${col}"></i>${escapeHtml(p.n)}` +
        `${p.b ? '<span class="muted" style="font-size:11px"> · 机</span>' : ''}</span>` +
        `<span class="bar"><b style="width:${Math.max(0, Math.min(100, p.h))}%"></b></span></span>` +
        `<span class="k">${p.k} 杀</span>`;
      frag.appendChild(li);
    });
    el.score.replaceChildren(frag);
    el.boardTime.textContent = j.st === 3 ? `已进行 ${j.t}s` : (STATE[j.st] || '');
    el.boardNote.textContent = j.mode === 3 ? '据点比分 ' + j.sa + ' : ' + j.sb : '按击杀排序';
  }

  function escapeHtml(s) {
    return String(s || '').replace(/[&<>"']/g, (c) =>
      ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  }

  /* ---------- 启动 ---------- */
  el.canvas.addEventListener('pointerdown', () => {
    if (selected && !ws) connect(selected);
  });
  window.addEventListener('resize', () => { if (lastData) draw(lastData); });

  poll();
  pollTimer = setInterval(poll, 3000);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) poll();
  });
})();
