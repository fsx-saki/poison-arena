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

  /* ---------- 二进制观战（和 App/网页版同一套快照） ---------- */
  const PALETTE = ['#4FC3F7', '#FF7043', '#66BB6A', '#FFD54F',
    '#BA68C8', '#4DD0E1', '#F06292', '#A1887F'];
  const MEME_FILE = {
    5: 'meme_naiwa', 7: 'meme_jiangbanya', 8: 'meme_suanniao', 9: 'meme_dagou',
    10: 'meme_hajimi', 11: 'meme_dingdongji', 12: 'meme_kunkun',
    13: 'meme_gugugaga', 14: 'meme_dafeiyu',
  };
  const IMG = {};
  Object.values(MEME_FILE).forEach((n) => {
    const im = new Image();
    im.src = 'assets/' + n + '.png';
    IMG[n] = im;
  });

  class Reader {
    constructor(bytes) {
      this.buf = bytes;
      this.d = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
      this.p = 0;
    }
    u8() { return this.d.getUint8(this.p++); }
    i8() { return this.d.getInt8(this.p++); }
    u16() { const v = this.d.getUint16(this.p); this.p += 2; return v; }
    i16() { const v = this.d.getInt16(this.p); this.p += 2; return v; }
    i32() { const v = this.d.getInt32(this.p); this.p += 4; return v; }
    f32() { const v = this.d.getFloat32(this.p); this.p += 4; return v; }
    b() { return this.u8() !== 0; }
    utf() {
      const n = this.u16();
      const s = new TextDecoder().decode(this.buf.subarray(this.p, this.p + n));
      this.p += n;
      return s;
    }
    skip(n) { this.p += n; }
  }

  const TILE_N = 96;

  function readSnap(r) {
    const s = {
      tick: r.i32(), state: r.u8(), time: r.f32(), countdown: r.f32(),
      cx: r.f32(), cy: r.f32(), radius: r.f32(), phaseLeft: r.f32(),
      phaseMode: r.u8(), dps: r.f32(), mapVer: r.i32(), hasMap: r.b(),
    };
    if (s.hasMap) {
      s.tiles = r.buf.subarray(r.p, r.p + TILE_N * TILE_N);
      r.skip(TILE_N * TILE_N);
    }
    s.n = r.u8();
    s.p = [];
    for (let i = 0; i < s.n; i++) {
      s.p.push({
        i: r.u8(), n: r.utf(), x: r.f32(), y: r.f32(), f: r.f32(), h: r.f32(),
        a: r.b(), sh: r.b(), d: r.i16(), k: r.i16(), c: r.u8(), w: r.u8(),
        rv: r.b(), mk: r.i8(), stun: r.f32(), cast: r.f32(), ch: r.f32(),
        combo: r.i8(), dis: r.f32(), blind: r.b(), sum: r.i8(), sumCd: r.f32(),
        inv: r.b(), skillCd: r.f32(), resp: r.f32(), tmp: r.f32(),
        swT: r.f32(), swM: r.f32(), swCh: r.i8(), team: r.i8(), dummy: r.b(),
      });
    }
    s.nW = r.u8(); s.waves = [];
    for (let i = 0; i < s.nW; i++) {
      s.waves.push({ x: r.f32(), y: r.f32(), ang: r.f32(), dist: r.f32(), half: r.f32(), reach: r.f32(), owner: r.i8() });
    }
    s.nF = r.u8(); s.fires = [];
    for (let i = 0; i < s.nF; i++) s.fires.push({ x: r.f32(), y: r.f32(), r: r.f32(), p: r.f32() });
    s.nG = r.u8(); s.lobs = [];
    for (let i = 0; i < s.nG; i++) {
      s.lobs.push({ x: r.f32(), y: r.f32(), tx: r.f32(), ty: r.f32(), p: r.f32(), owner: r.i8() });
    }
    s.nb = r.u8(); s.bullets = [];
    for (let i = 0; i < s.nb; i++) {
      s.bullets.push({ x: r.f32(), y: r.f32(), vx: r.f32(), vy: r.f32(), owner: r.i8(), kind: r.i8() });
    }
    s.nA = r.u8(); s.arcs = [];
    for (let i = 0; i < s.nA; i++) {
      s.arcs.push({ x: r.f32(), y: r.f32(), ang: r.f32(), r: r.f32(), half: r.f32(), t: r.f32() });
    }
    s.ne = r.u8(); s.events = [];
    for (let i = 0; i < s.ne; i++) s.events.push({ k: r.i8(), x: r.f32(), y: r.f32(), a: r.i32() });
    s.mode = r.u8();
    s.scoreA = r.i16();
    s.scoreB = r.i16();
    s.zoneX = r.f32();
    s.zoneY = r.f32();
    s.zoneR = r.f32();
    const cn = r.u8();
    s.cap = [];
    for (let i = 0; i < cn; i++) s.cap.push(r.i16());
    // 追加段：起飞/连击/普攻冷却 + 叮咚鸡虚影；老服务器没有这两段，读不到就算了
    s.ph = [];
    try {
      const pn = r.u8();
      for (let i = 0; i < pn; i++) { r.b(); r.i8(); r.f32(); }
      const hn = r.u8();
      for (let i = 0; i < hn; i++) {
        s.ph.push({ x: r.f32(), y: r.f32(), owner: r.i8(), life: r.f32() });
      }
    } catch (e) {
      s.ph = [];
    }
    return s;
  }

  function snapToView(s) {
    return {
      room: selected, st: s.state, mode: s.mode, t: Math.round(s.time),
      cd: Math.ceil(s.countdown),
      zx: Math.round(s.zoneX), zy: Math.round(s.zoneY), zr: Math.round(s.zoneR),
      cx: Math.round(s.cx), cy: Math.round(s.cy), r: Math.round(s.radius),
      sa: s.scoreA, sb: s.scoreB, ph: s.phaseMode, pl: Math.round(s.phaseLeft),
      mv: s.mapVer, mw: TILE_N, mh: TILE_N, ts: 64,
      p: s.p.map((q, idx) => ({
        i: q.i, n: q.n, x: q.x, y: q.y, f: q.f, h: q.h,
        a: q.a ? 1 : 0, k: q.k, w: q.w, t: q.team, c: q.c,
        b: q.dummy ? 1 : 0, s: s.cap[idx] || 0,   // cap[] 按快照顺序，不是 id
      })),
      _snap: s,
    };
  }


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
  let binBuf = new Uint8Array(0);
  const fxList = [];

  function concatBytes(a, b) {
    const out = new Uint8Array(a.length + b.length);
    out.set(a); out.set(b, a.length);
    return out;
  }

  function drainBin() {
    while (binBuf.length >= 4) {
      const n = new DataView(binBuf.buffer, binBuf.byteOffset, 4).getUint32(0);
      if (n <= 0 || n > (1 << 20)) { binBuf = new Uint8Array(0); return; }
      if (binBuf.length < 4 + n) return;
      const body = binBuf.subarray(4, 4 + n);
      binBuf = binBuf.subarray(4 + n);
      if (body[0] !== 12) continue;                    // 只认快照
      const snap = readSnap(new Reader(body.subarray(1)));
      if (snap.hasMap) mapCache = { ver: snap.mapVer, bytes: snap.tiles };
      spawnFx(snap.events);
      const j = snapToView(snap);
      lastData = j;
      showEmpty(null);
      draw(j);
      renderBoard(j);
    }
  }

  const FX_LIFE = { 1: 240, 2: 320, 3: 560, 4: 600, 5: 520, 9: 420, 10: 300, 13: 260 };
  function spawnFx(events) {
    const now = performance.now();
    (events || []).forEach((e) => {
      if (!FX_LIFE[e.k]) return;
      fxList.push({ k: e.k, x: e.x, y: e.y, at: now });
      if (fxList.length > 40) fxList.shift();
    });
  }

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
    return `${proto}//${location.host}/arena/ws?room=${encodeURIComponent(roomId)}&mode=spec&bin=1`;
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
    sock.binaryType = 'arraybuffer';
    sock.onopen = () => { opened = true; showEmpty(null); };
    sock.onmessage = (ev) => {
      if (ws !== sock) return;                 // 已经被切走的旧连接
      if (typeof ev.data !== 'string') {
        binBuf = concatBytes(binBuf, new Uint8Array(ev.data));
        drainBin();
        return;
      }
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

    // 子弹、火场、榴弹落点、冲击波（只有二进制快照才有）
    const sn = j._snap;
    if (sn) {
      (sn.fires || []).forEach((f) => {
        ctx.beginPath();
        ctx.arc(sx(f.x), sy(f.y), Math.max(1.5, Math.abs(f.r) * k), 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(255,138,80,.18)';
        ctx.fill();
      });
      (sn.lobs || []).forEach((g) => {
        ctx.beginPath();
        ctx.arc(sx(g.tx), sy(g.ty), Math.max(2, 110 * k), 0, Math.PI * 2);
        ctx.strokeStyle = 'rgba(255,180,90,.55)';
        ctx.lineWidth = Math.max(1, 2.2 * k);
        ctx.setLineDash([3, 3]);
        ctx.stroke();
        ctx.setLineDash([]);
      });
      (sn.waves || []).forEach((wv) => {
        ctx.save();
        ctx.translate(sx(wv.x), sy(wv.y));
        ctx.rotate(wv.ang || 0);
        ctx.beginPath();
        ctx.arc((wv.dist || 0) * k, 0, Math.max(2, (wv.reach || 60) * k),
          -(wv.half || 0.6), (wv.half || 0.6));
        ctx.strokeStyle = 'rgba(255,224,130,.7)';
        ctx.lineWidth = Math.max(1, 6 * k);
        ctx.stroke();
        ctx.restore();
      });
      (sn.ph || []).forEach((ph) => {
        const a = Math.max(0, Math.min(1, ph.life / 0.7));
        ctx.beginPath();
        ctx.arc(sx(ph.x), sy(ph.y), Math.max(2, 26 * k), 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(255,240,170,' + (0.14 * a) + ')';
        ctx.fill();
        ctx.strokeStyle = 'rgba(255,235,150,' + (0.7 * a) + ')';
        ctx.lineWidth = Math.max(1, 2 * k);
        ctx.stroke();
      });
      (sn.bullets || []).forEach((b) => {
        ctx.beginPath();
        ctx.moveTo(sx(b.x), sy(b.y));
        ctx.lineTo(sx(b.x - b.vx * 0.03), sy(b.y - b.vy * 0.03));
        ctx.strokeStyle = b.owner >= 0 ? 'rgba(255,235,170,.85)' : 'rgba(255,150,150,.8)';
        ctx.lineWidth = Math.max(1, 4 * k);
        ctx.stroke();
      });
      (sn.arcs || []).forEach((a) => {
        ctx.beginPath();
        ctx.arc(sx(a.x), sy(a.y), Math.max(2, a.r * k), a.ang - a.half, a.ang + a.half);
        ctx.strokeStyle = 'rgba(255,240,180,' + Math.max(0, 1 - a.t / 0.35) + ')';
        ctx.lineWidth = Math.max(1, 6 * k);
        ctx.stroke();
      });
      const now = performance.now();
      for (let i = fxList.length - 1; i >= 0; i--) {
        const f = fxList[i];
        const life = FX_LIFE[f.k];
        const age = now - f.at;
        if (age > life) { fxList.splice(i, 1); continue; }
        const t = age / life;
        ctx.globalAlpha = 1 - t;
        const px = sx(f.x), py = sy(f.y);
        if (f.k === 5) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 190 * k * (0.35 + 0.75 * t)), 0, Math.PI * 2);
          ctx.fillStyle = 'rgba(255,150,60,.3)';
          ctx.fill();
          ctx.strokeStyle = 'rgba(255,210,120,.85)';
          ctx.lineWidth = Math.max(1, 6 * k);
          ctx.stroke();
        } else if (f.k === 1) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 40 * k * (0.3 + t)), 0, Math.PI * 2);
          ctx.strokeStyle = 'rgba(255,224,150,.9)';
          ctx.lineWidth = Math.max(1, 3 * k);
          ctx.stroke();
        } else if (f.k === 2) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 56 * k * (0.5 + t)), 0, Math.PI * 2);
          ctx.strokeStyle = 'rgba(220,240,255,.85)';
          ctx.lineWidth = Math.max(1, 2.6 * k);
          ctx.stroke();
        } else if (f.k === 3) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 70 * k * (0.3 + t)), 0, Math.PI * 2);
          ctx.strokeStyle = 'rgba(180,190,200,.6)';
          ctx.lineWidth = Math.max(1, 3 * k);
          ctx.stroke();
        } else if (f.k === 9) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 46 * k * (0.4 + t)), 0, Math.PI * 2);
          ctx.strokeStyle = 'rgba(140,232,178,.9)';
          ctx.lineWidth = Math.max(1, 2.6 * k);
          ctx.stroke();
        } else if (f.k === 10) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(1.5, 22 * k * (0.5 + t)), 0, Math.PI * 2);
          ctx.fillStyle = 'rgba(255,150,70,.45)';
          ctx.fill();
        } else if (f.k === 4) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 60 * k * (0.6 + t)), 0, Math.PI * 2);
          ctx.strokeStyle = 'rgba(160,110,190,.5)';
          ctx.lineWidth = Math.max(1, 2.4 * k);
          ctx.stroke();
        } else if (f.k === 13) {
          ctx.beginPath();
          ctx.arc(px, py, Math.max(2, 34 * k * (0.4 + t)), 0, Math.PI * 2);
          ctx.strokeStyle = 'rgba(255,236,170,.85)';
          ctx.lineWidth = Math.max(1, 2.4 * k);
          ctx.stroke();
        }
        ctx.globalAlpha = 1;
      }
    }

    const showP = j.st >= 2;   // 大厅/选人阶段还没落点
    const players = showP && Array.isArray(j.p) ? j.p.slice() : [];
    players.sort((a, b) => (a.a === b.a ? b.k - a.k : b.a - a.a));
    const label = size > 360;

    players.forEach((p) => {
      const x = sx(p.x), y = sy(p.y);
      const col = PALETTE[p.c % PALETTE.length];
      const r = Math.max(3, 26 * k * 1.1);
      const file = MEME_FILE[Math.abs(p.w) % 15];
      const im = file ? IMG[file] : null;
      const useSprite = !!(im && im.complete && im.naturalWidth > 0);

      if (!p.a) {
        ctx.globalAlpha = 0.35;
        ctx.beginPath();
        ctx.moveTo(x - r, y - r); ctx.lineTo(x + r, y + r);
        ctx.moveTo(x + r, y - r); ctx.lineTo(x - r, y + r);
        ctx.strokeStyle = '#67716E';
        ctx.lineWidth = 1.4;
        ctx.stroke();
        ctx.globalAlpha = 1;
        return;
      }

      // 人物底下的一团微光：小地图上人物只有十几像素，加光才看得见
      const gr = ctx.createRadialGradient(x, y - r, 0, x, y - r, r * 3.2);
      gr.addColorStop(0, col + 'AA');
      gr.addColorStop(1, col + '00');
      ctx.beginPath();
      ctx.arc(x, y - r * 0.6, r * 3.2, 0, Math.PI * 2);
      ctx.fillStyle = gr;
      ctx.fill();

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

      if (useSprite) {
        const th = Math.max(19, 300 * k);
        const tw = th * im.naturalWidth / im.naturalHeight;
        ctx.save();
        if (Math.cos(p.f || 0) > 0.15) {
          ctx.translate(x, 0);
          ctx.scale(-1, 1);
          ctx.drawImage(im, -tw / 2, y - th * 0.9, tw, th);
        } else {
          ctx.drawImage(im, x - tw / 2, y - th * 0.9, tw, th);
        }
        ctx.restore();
      } else {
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
      }

      if (label) {
        const ly = y - (useSprite ? Math.max(19, 300 * k) * 0.95 : r) - 6;
        ctx.font = '500 10.5px "Song Yuan","Noto Serif SC",serif';
        ctx.textAlign = 'center';
        ctx.fillStyle = 'rgba(0,0,0,.65)';
        ctx.fillText(p.n, x + 0.6, ly + 0.6);
        ctx.fillStyle = p.b ? '#B9C4C1' : '#E4DFD1';
        ctx.fillText(p.n, x, ly);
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
      const col = PALETTE[p.c % PALETTE.length];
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
