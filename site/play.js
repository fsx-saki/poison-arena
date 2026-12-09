/*
 * 网页版客户端：跟手机 App、机器人进同一个房间。
 *
 * 协议见 Proto.java / GameServer.readSnap：WS 二进制帧，帧内是
 *   4 字节长度(含类型) + 1 字节类型 + 负载
 * 一条 WS 消息里可能有多帧，必须按字节流切。
 */
(() => {
  'use strict';

  const T = {
    HELLO: 1, INPUT: 2, CLASS: 3, READY: 4,
    WELCOME: 10, LOBBY: 11, SNAP: 12, OVER: 13, DENY: 14,
  };
  const ST = ['大厅', '选人', '倒计时', '对局中', '结算'];
  const MODE = ['毒圈乱斗', '无限复活', '训练营', '据点争夺'];
  const WORLD = 48 * 64, HALF = WORLD / 2, TILE = 64;

  const WEAPONS = [
    ['步枪手', '连射'], ['狙击手', '一枪穿两人'], ['霰弹手', '贴脸六连'],
    ['榴弹手', '抛射爆炸'], ['火焰法师', '烧地'], ['奶蛙', '蓄力冲击'],
    ['老牧师', '印记'], ['酱板鸭', '投掷'], ['蒜鸟', '气味'],
    ['大狗叫', '吼'], ['哈基米', '连哈'], ['叮咚鸡', '叮咚'],
    ['坤坤', '滑铲'], ['咕咕嘎嘎', '冲刺'], ['大肥鱼', '咸鱼'],
  ];
  const SUMMONERS = ['盾', '闪', '疗', '晕'];
  const PALETTE = ['#4FC3F7', '#FF7043', '#66BB6A', '#FFD54F',
    '#BA68C8', '#4DD0E1', '#F06292', '#A1887F'];
  const TILE_COL = { 1: '#1B3323', 2: '#153546', 3: '#2E3A3E' };

  const $ = (id) => document.getElementById(id);
  const canvas = $('game');
  const ctx = canvas.getContext('2d');

  const G = {
    ws: null, buf: new Uint8Array(0),
    myId: -1, room: null, mode: 0, state: -1,
    joined: false, ready: false,
    myWeapon: 0, mySummoner: 0,
    snap: null, rooms: [],
    lastSnapAt: 0, overRows: null,
    mapCanvas: null, mapVer: -1,
  };

  const inState = { mx: 0, my: 0, ax: 0, ay: 0, fire: false, skill: 0, sum: 0, manualAimAt: 0 };
  const keys = new Set();

  /* ---------------- 二进制读写 ---------------- */
  class R {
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

  function frame(type, payload) {
    const body = new Uint8Array(1 + payload.length);
    body[0] = type;
    body.set(payload, 1);
    const out = new Uint8Array(4 + body.length);
    new DataView(out.buffer).setUint32(0, body.length);
    out.set(body, 4);
    return out;
  }

  function inputPayload() {
    const b = new Uint8Array(21);
    const v = new DataView(b.buffer);
    v.setFloat32(0, inState.mx);
    v.setFloat32(4, inState.my);
    v.setFloat32(8, inState.ax);
    v.setFloat32(12, inState.ay);
    b[16] = inState.fire ? 1 : 0;
    b[17] = 0;                    // 举盾（旧字段）
    b[18] = inState.sum ? 1 : 0;
    b[19] = inState.skill ? 1 : 0;
    b[20] = 1;                    // aimSnap：直接对准
    return b;
  }

  /* ---------------- 连接 ---------------- */
  function wsUrl(room, name) {
    const proto = location.protocol === 'https:' ? 'wss' : 'ws';
    return `${proto}://${location.host}/arena/ws?room=${encodeURIComponent(room)}&mode=play&name=${encodeURIComponent(name)}`;
  }

  function join(room, name) {
    leave();
    G.room = room;
    G.joined = false;
    $('roomLabel').textContent = `连接 ${room}…`;
    let sock;
    try { sock = new WebSocket(wsUrl(room, name)); } catch (e) { showMsg('连不上', String(e)); return; }
    sock.binaryType = 'arraybuffer';
    G.ws = sock;
    sock.onopen = () => {
      G.joined = true;
      hide('ovJoin');
    };
    sock.onmessage = (ev) => {
      if (G.ws !== sock) return;
      if (typeof ev.data === 'string') { showMsg('房间提示', ev.data); return; }
      G.buf = concat(G.buf, new Uint8Array(ev.data));
      try { drain(); } catch (err) { console.error(err); }
    };
    sock.onclose = () => {
      if (G.ws !== sock) return;
      G.ws = null;
      G.joined = false;
      $('roomLabel').textContent = '未连接';
      if (G.state === 3) showMsg('掉线了', '对局中连接断了，点「回大厅」重新进房。');
      else show('ovJoin');
    };
    sock.onerror = () => {};
  }

  function leave() {
    if (G.ws) {
      try { G.ws.close(); } catch (e) {}
      G.ws = null;
    }
    G.joined = false;
    G.myId = -1;
    G.snap = null;
    G.state = -1;
    $('roomLabel').textContent = '未连接';
  }

  function showMsg(title, body) {
    $('msgTitle').textContent = title;
    $('msgBody').textContent = body;
    show('ovMsg');
  }

  function concat(a, b) {
    const out = new Uint8Array(a.length + b.length);
    out.set(a); out.set(b, a.length);
    return out;
  }

  function drain() {
    while (G.buf.length >= 4) {
      const n = new DataView(G.buf.buffer, G.buf.byteOffset, 4).getUint32(0);
      if (n <= 0 || n > (1 << 20)) { G.buf = new Uint8Array(0); return; }
      if (G.buf.length < 4 + n) return;
      const body = G.buf.subarray(4, 4 + n);
      G.buf = G.buf.subarray(4 + n);
      handleFrame(body);
    }
  }

  function handleFrame(body) {
    const r = new R(body);
    const type = r.u8();
    if (type === T.WELCOME) {
      G.myId = r.u8();
      G.ready = false;
      renderLobby(null);
    } else if (type === T.LOBBY) {
      const state = r.u8();
      const mode = r.u8();
      const n = r.u8();
      const players = [];
      for (let i = 0; i < n; i++) {
        players.push({
          id: r.u8(), name: r.utf(), bot: r.b(), weapon: r.u8(),
          ready: r.b(), picked: r.b(), summoner: r.u8(),
        });
      }
      G.mode = mode;
      G.state = state;
      renderLobby(players);
    } else if (type === T.SNAP) {
      G.snap = readSnap(r);
      G.mode = G.snap.mode;
      G.state = G.snap.state;
      G.lastSnapAt = performance.now();
      syncOverlays();
    } else if (type === T.OVER) {
      const n = r.u8();
      const rows = [];
      for (let i = 0; i < n; i++) {
        rows.push({
          id: r.u8(), name: r.utf(), survival: r.f32(),
          damage: r.i16(), kills: r.i16(), color: r.u8(), score: 0,
        });
      }
      try { rows.forEach((row) => { row.score = r.i16(); }); } catch (e) {}
      G.overRows = rows;
      renderOver();
    } else if (type === T.DENY) {
      showMsg('进不去', r.utf());
    }
  }

  /* ---------------- 快照解析 ---------------- */
  function readSnap(r) {
    const s = {
      tick: r.i32(), state: r.u8(), time: r.f32(), countdown: r.f32(),
      cx: r.f32(), cy: r.f32(), radius: r.f32(), phaseLeft: r.f32(),
      phaseMode: r.u8(), dps: r.f32(), mapVer: r.i32(), hasMap: r.b(),
    };
    if (s.hasMap) {
      s.tiles = r.buf.subarray(r.p, r.p + WORLD / TILE * (WORLD / TILE));
      r.skip(WORLD / TILE * (WORLD / TILE));
    }
    const n = s.n = r.u8();
    s.p = [];
    for (let i = 0; i < n; i++) {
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
    try {
      s.mode = r.u8();
      s.scoreA = r.i16();
      s.scoreB = r.i16();
      s.zoneX = r.f32();
      s.zoneY = r.f32();
      s.zoneR = r.f32();
      const cn = r.u8();
      s.cap = [];
      for (let i = 0; i < cn; i++) s.cap.push(r.i16());
    } catch (e) {
      s.mode = 0; s.scoreA = s.scoreB = 0; s.zoneX = s.zoneY = 0; s.zoneR = 0; s.cap = [];
    }
    return s;
  }

  /* ---------------- 界面切换 ---------------- */
  const show = (id) => { $(id).hidden = false; };
  const hide = (id) => { $(id).hidden = true; };

  function syncOverlays() {
    if (!G.joined) return;
    const st = G.state;
    if (st === 0) {
      hide('ovPick'); hide('ovOver');
      show('ovLobby');
    } else if (st === 1) {
      hide('ovLobby'); hide('ovOver');
      renderPick();
      show('ovPick');
    } else if (st === 2 || st === 3) {
      hide('ovLobby'); hide('ovPick'); hide('ovOver');
    } else if (st === 4) {
      hide('ovLobby'); hide('ovPick');
      if (G.overRows) show('ovOver');
    }
    $('roomLabel').textContent = `${G.room || ''} · ${MODE[G.mode] || ''}`;
  }

  function renderLobby(players) {
    if (!G.joined) return;
    if (!players) players = G.lastLobby || [];
    G.lastLobby = players;
    const st = G.state;
    const list = $('lobbyList');
    list.textContent = '';
    let me = null;
    players.forEach((p) => {
      const li = document.createElement('li');
      if (p.id === G.myId) { li.className = 'me'; me = p; }
      const left = document.createElement('span');
      left.textContent = p.name + (p.bot ? ' · 机' : '');
      const right = document.createElement('em');
      const label = p.picked ? (WEAPONS[p.weapon] ? WEAPONS[p.weapon][0] : '已选')
        : p.ready ? '已准备' : '等待';
      right.textContent = label;
      if (p.ready || p.picked) right.className = 'ok';
      li.append(left, right);
      list.append(li);
    });
    if (me) G.ready = me.ready;
    $('btnReady').textContent = G.ready ? '取消准备' : '准备';
    $('btnReady').disabled = st !== 0;
    $('lobbyTitle').textContent = st === 0 ? '大厅' : '选人';
    if (st === 1) {
      $('lobbySub').textContent = '正在选角色，选完自动开局。';
      hide('ovLobby');
      show('ovPick');
    } else {
      $('lobbySub').textContent = '全部准备好就进选人；机器人会自动就绪。';
      if (G.state === 0) { show('ovLobby'); hide('ovPick'); }
    }
  }

  function renderPick() {
    const grid = $('pickGrid');
    if (!grid.childElementCount) {
      WEAPONS.forEach(([name, desc], i) => {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'pick';
        b.dataset.w = String(i);
        b.innerHTML = `${name}<small>${desc}</small>`;
        b.addEventListener('click', () => {
          G.myWeapon = i;
          pick();
        });
        grid.append(b);
      });
      const row = $('sumRow');
      SUMMONERS.forEach((name, i) => {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'pick';
        b.dataset.s = String(i);
        b.textContent = name;
        b.addEventListener('click', () => {
          G.mySummoner = i;
          pick();
        });
        row.append(b);
      });
    }
    [...grid.children].forEach((b) => b.classList.toggle('on', Number(b.dataset.w) === G.myWeapon));
    [...$('sumRow').children].forEach((b) => b.classList.toggle('on', Number(b.dataset.s) === G.mySummoner));
  }

  function pick() {
    if (!G.ws || !G.joined || G.state !== 1) return;
    G.ws.send(frame(T.CLASS, new Uint8Array([G.myWeapon, G.mySummoner])));
    renderPick();
  }

  function renderOver() {
    const rows = G.overRows || [];
    const cap = G.mode === 3;
    $('colA').textContent = cap ? '据点分' : '存活';
    const body = $('resBody');
    body.textContent = '';
    rows.forEach((row, i) => {
      const tr = document.createElement('tr');
      if (row.id === G.myId) tr.className = 'me';
      const cells = [
        '#' + (i + 1), row.name,
        cap ? row.score + ' 分' : row.survival.toFixed(1) + 's',
        String(row.damage), String(row.kills),
      ];
      cells.forEach((c) => {
        const td = document.createElement('td');
        td.textContent = c;
        tr.append(td);
      });
      body.append(tr);
    });
    $('overSub').textContent = cap ? '按据点分排名，先到 60 分获胜。' : '按击杀、存活排名。';
    show('ovOver');
  }

  /* ---------------- 房间列表 ---------------- */
  async function loadRooms() {
    const box = $('roomList');
    box.textContent = '正在刷新…';
    try {
      const res = await fetch('/arena/api/rooms', { cache: 'no-store' });
      const data = await res.json();
      const rooms = data.rooms || [];
      box.textContent = '';
      if (!rooms.length) box.textContent = '现在没有开着的房。';
      rooms.forEach((r) => {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'roomcard';
        const open = r.state === 0;
        b.disabled = !open;
        b.innerHTML = `<strong>${r.name}</strong><span>${MODE[r.mode] || ''} · ${ST[r.state] || ''}` +
          (open ? ` · ${r.players} 人` : ' · 对局中') + '</span>';
        if (open) b.addEventListener('click', () => join(r.id, nameValue()));
        box.append(b);
      });
    } catch (e) {
      box.textContent = '房间列表拉不到，稍后再试。';
    }
  }

  function nameValue() {
    const v = $('nameInput').value.trim().slice(0, 8);
    if (v) { localStorage.setItem('pa_name', v); return v; }
    const gen = '网页' + Math.floor(Math.random() * 900 + 100);
    localStorage.setItem('pa_name', gen);
    return gen;
  }

  /* ---------------- 输入 ---------------- */
  function norm(x, y) {
    const l = Math.hypot(x, y);
    if (l < 1e-4) return [0, 0];
    return [x / l, y / l];
  }

  const stick = $('stick'), knob = $('knob');
  let stickId = null, stickOrigin = { x: 0, y: 0 };
  stick.addEventListener('pointerdown', (e) => {
    stick.setPointerCapture(e.pointerId);
    stickId = e.pointerId;
    const r = stick.getBoundingClientRect();
    stickOrigin = { x: r.left + r.width / 2, y: r.top + r.height / 2 };
    moveStick(e.clientX, e.clientY);
  });
  stick.addEventListener('pointermove', (e) => {
    if (e.pointerId !== stickId) return;
    moveStick(e.clientX, e.clientY);
  });
  const endStick = (e) => {
    if (e.pointerId !== stickId) return;
    stickId = null;
    inState.mx = inState.my = 0;
    knob.style.transform = '';
  };
  stick.addEventListener('pointerup', endStick);
  stick.addEventListener('pointercancel', endStick);

  function moveStick(cx, cy) {
    const max = stick.clientWidth * 0.34;
    let dx = cx - stickOrigin.x, dy = cy - stickOrigin.y;
    const l = Math.hypot(dx, dy);
    if (l > max) { dx = dx / l * max; dy = dy / l * max; }
    const [mx, my] = norm(dx, dy);
    const k = Math.min(1, l / max);
    inState.mx = mx * k;
    inState.my = my * k;
    knob.style.transform = `translate(${dx}px, ${dy}px)`;
  }

  // 画布上拖动 = 手动瞄准（拖动期间持续开火）
  let aimId = null;
  canvas.addEventListener('pointerdown', (e) => {
    if (e.clientX < canvas.clientWidth * 0.35) return;   // 左侧留给摇杆
    aimId = e.pointerId;
    canvas.setPointerCapture(e.pointerId);
    updateAimFromPoint(e.clientX, e.clientY);
    inState.fire = true;
  });
  canvas.addEventListener('pointermove', (e) => {
    if (e.pointerId !== aimId) return;
    updateAimFromPoint(e.clientX, e.clientY);
  });
  const endAim = (e) => {
    if (e.pointerId !== aimId) return;
    aimId = null;
    inState.fire = false;
  };
  canvas.addEventListener('pointerup', endAim);
  canvas.addEventListener('pointercancel', endAim);

  function updateAimFromPoint(cx, cy) {
    const me = myPlayer();
    if (!me) return;
    const cam = camera();
    const rect = canvas.getBoundingClientRect();
    const wx = cam.x + (cx - rect.left - rect.width / 2) / cam.zoom;
    const wy = cam.y + (cy - rect.top - rect.height / 2) / cam.zoom;
    const [ax, ay] = norm(wx - me.x, wy - me.y);
    inState.ax = ax; inState.ay = ay;
    inState.manualAimAt = performance.now();
  }

  const fireBtn = $('btnFire');
  fireBtn.addEventListener('pointerdown', (e) => { e.preventDefault(); inState.fire = true; });
  const fireUp = () => { inState.fire = false; };
  fireBtn.addEventListener('pointerup', fireUp);
  fireBtn.addEventListener('pointercancel', fireUp);
  fireBtn.addEventListener('pointerleave', fireUp);

  $('btnSkill').addEventListener('click', () => { inState.skill = 1; });
  $('btnSum').addEventListener('click', () => { inState.sum = 1; });

  addEventListener('keydown', (e) => {
    keys.add(e.key.toLowerCase());
    if (e.key === ' ') e.preventDefault();
    if (e.key.toLowerCase() === 'j') inState.skill = 1;
    if (e.key.toLowerCase() === 'k') inState.sum = 1;
  });
  addEventListener('keyup', (e) => keys.delete(e.key.toLowerCase()));
  addEventListener('blur', () => { keys.clear(); inState.fire = false; });

  function keyboardMove() {
    let x = 0, y = 0;
    if (keys.has('a') || keys.has('arrowleft')) x -= 1;
    if (keys.has('d') || keys.has('arrowright')) x += 1;
    if (keys.has('w') || keys.has('arrowup')) y -= 1;
    if (keys.has('s') || keys.has('arrowdown')) y += 1;
    if (x || y) {
      const [mx, my] = norm(x, y);
      inState.mx = mx; inState.my = my;
    }
  }

  let mouseAim = { x: 0, y: 0, on: false };
  canvas.addEventListener('mousemove', (e) => {
    if (e.pointerType !== 'mouse') return;
    mouseAim = { x: e.clientX, y: e.clientY, on: true };
  });
  canvas.addEventListener('mousedown', (e) => {
    if (e.button === 0) inState.fire = true;
  });
  addEventListener('mouseup', () => { if (!aimId) inState.fire = false; });

  /* ---------------- 发送 ---------------- */
  setInterval(() => {
    if (!G.ws || !G.joined) return;
    if (G.state === 2 || G.state === 3 || G.state === 1) {
      sendInput();
    }
    inState.skill = 0;
    inState.sum = 0;
  }, 33);

  function sendInput() {
    const me = myPlayer();
    if (me) {
      if (G.state === 3 && inState.manualAimAt + 1200 < performance.now()) {
        const t = nearestEnemy(me);
        if (t) {
          const [ax, ay] = norm(t.x - me.x, t.y - me.y);
          inState.ax = ax; inState.ay = ay;
        }
      }
      if (mouseAim.on && !aimId) {
        const cam = camera();
        const rect = canvas.getBoundingClientRect();
        const wx = cam.x + (mouseAim.x - rect.left - rect.width / 2) / cam.zoom;
        const wy = cam.y + (mouseAim.y - rect.top - rect.height / 2) / cam.zoom;
        if (Math.hypot(wx - me.x, wy - me.y) > 30) {
          const [ax, ay] = norm(wx - me.x, wy - me.y);
          inState.ax = ax; inState.ay = ay;
          inState.manualAimAt = performance.now();
        }
      }
    }
    G.ws.send(frame(T.INPUT, inputPayload()));
  }

  function myPlayer() {
    const s = G.snap;
    if (!s || G.myId < 0) return null;
    return s.p.find((p) => p.i === G.myId) || null;
  }

  function nearestEnemy(me) {
    const s = G.snap;
    if (!s) return null;
    let best = null, bd = 1e9;
    s.p.forEach((p) => {
      if (p.i === me.i || !p.a || p.dummy) return;
      const d = Math.hypot(p.x - me.x, p.y - me.y);
      if (d < bd) { bd = d; best = p; }
    });
    return best;
  }

  /* ---------------- 渲染 ---------------- */
  function fit() {
    const dpr = Math.min(2, devicePixelRatio || 1);
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (canvas.width !== Math.round(w * dpr)) {
      canvas.width = Math.round(w * dpr);
      canvas.height = Math.round(h * dpr);
    }
    return { dpr, w, h };
  }

  function camera() {
    const { w, h } = fit();
    const me = myPlayer();
    const s = G.snap;
    let x = me ? me.x : (s ? s.zoneX || 0 : 0);
    let y = me ? me.y : (s ? s.zoneY || 0 : 0);
    const zoom = Math.min(w, h) / 1500;
    x = Math.max(-HALF + w / 2 / zoom, Math.min(HALF - w / 2 / zoom, x));
    y = Math.max(-HALF + h / 2 / zoom, Math.min(HALF - h / 2 / zoom, y));
    return { x, y, zoom, w, h };
  }

  function paintMap(tiles) {
    const N = WORLD / TILE;
    const cell = 16;
    const mc = document.createElement('canvas');
    mc.width = mc.height = N * cell;
    const c = mc.getContext('2d');
    for (let ty = 0; ty < N; ty++) {
      for (let tx = 0; tx < N; tx++) {
        const t = tiles[ty * N + tx];
        if (!t) continue;
        c.fillStyle = TILE_COL[t] || '#2E3A3E';
        c.fillRect(tx * cell, ty * cell, cell + 0.5, cell + 0.5);
      }
    }
    G.mapCanvas = mc;
  }

  function draw() {
    const { dpr, w, h } = fit();
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = '#080D0E';
    ctx.fillRect(0, 0, w, h);

    const s = G.snap;
    if (!s) return;
    if (s.hasMap && G.mapVer !== s.mapVer) {
      paintMap(s.tiles);
      G.mapVer = s.mapVer;
    }

    const cam = camera();
    ctx.save();
    ctx.translate(w / 2, h / 2);
    ctx.scale(cam.zoom, cam.zoom);
    ctx.translate(-cam.x, -cam.y);

    if (G.mapCanvas) ctx.drawImage(G.mapCanvas, -HALF, -HALF, WORLD, WORLD);

    // 毒圈
    if (s.mode === 0 && s.state >= 2 && s.radius > 0) {
      ctx.save();
      ctx.beginPath();
      ctx.rect(-HALF, -HALF, WORLD, WORLD);
      ctx.arc(s.cx, s.cy, s.radius, 0, Math.PI * 2, true);
      ctx.fillStyle = 'rgba(74,45,80,.5)';
      ctx.fill();
      ctx.restore();
      ctx.beginPath();
      ctx.arc(s.cx, s.cy, s.radius, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(214,120,126,.7)';
      ctx.lineWidth = 8;
      ctx.stroke();
    }
    // 据点圈
    if (s.mode === 3 && s.zoneR > 0) {
      ctx.beginPath();
      ctx.arc(s.zoneX, s.zoneY, s.zoneR, 0, Math.PI * 2);
      ctx.fillStyle = 'rgba(159,191,199,.10)';
      ctx.fill();
      ctx.strokeStyle = 'rgba(159,191,199,.65)';
      ctx.lineWidth = 8;
      ctx.stroke();
    }

    // 燃烧地面
    (s.fires || []).forEach((f) => {
      ctx.beginPath();
      ctx.arc(f.x, f.y, Math.abs(f.r), 0, Math.PI * 2);
      ctx.fillStyle = 'rgba(255,138,80,.16)';
      ctx.fill();
    });

    // 榴弹落点
    (s.lobs || []).forEach((g) => {
      ctx.beginPath();
      ctx.arc(g.tx, g.ty, 110, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(255,180,90,.55)';
      ctx.lineWidth = 4;
      ctx.setLineDash([14, 12]);
      ctx.stroke();
      ctx.setLineDash([]);
    });

    // 奶蛙冲击波
    (s.waves || []).forEach((wv) => {
      ctx.save();
      ctx.translate(wv.x, wv.y);
      ctx.rotate(wv.ang);
      ctx.beginPath();
      const d = wv.dist || 0;
      ctx.arc(d, 0, wv.reach || 60, -wv.half || -0.6, wv.half || 0.6);
      ctx.strokeStyle = 'rgba(255,224,130,.7)';
      ctx.lineWidth = 10;
      ctx.stroke();
      ctx.restore();
    });

    // 弹道
    (s.bullets || []).forEach((b) => {
      const len = Math.hypot(b.vx, b.vy);
      const k = len > 1 ? 1 / len : 0;
      ctx.beginPath();
      ctx.moveTo(b.x, b.y);
      ctx.lineTo(b.x - b.vx * 0.02, b.y - b.vy * 0.02);
      ctx.strokeStyle = b.owner === G.myId ? 'rgba(255,240,180,.9)' : 'rgba(255,150,150,.75)';
      ctx.lineWidth = 7;
      ctx.lineCap = 'round';
      ctx.stroke();
    });

    // 弧形斩击
    (s.arcs || []).forEach((a) => {
      ctx.beginPath();
      ctx.arc(a.x, a.y, a.r, a.ang - a.half, a.ang + a.half);
      ctx.strokeStyle = 'rgba(255,240,180,' + Math.max(0, 1 - a.t / 0.35) + ')';
      ctx.lineWidth = 10;
      ctx.stroke();
    });

    // 玩家
    const me = myPlayer();
    s.p.forEach((p) => {
      if (!p.a) return;
      const col = p.dummy ? '#9E9E9E' : PALETTE[Math.abs(p.c) % PALETTE.length];
      ctx.beginPath();
      ctx.arc(p.x, p.y, 24, 0, Math.PI * 2);
      ctx.fillStyle = col;
      ctx.fill();
      if (p.sh) {
        ctx.beginPath();
        ctx.arc(p.x, p.y, 33, 0, Math.PI * 2);
        ctx.strokeStyle = 'rgba(140,220,255,.8)';
        ctx.lineWidth = 5;
        ctx.stroke();
      }
      if (p.inv) {
        ctx.beginPath();
        ctx.arc(p.x, p.y, 30, 0, Math.PI * 2);
        ctx.strokeStyle = 'rgba(255,255,255,.7)';
        ctx.lineWidth = 4;
        ctx.stroke();
      }
      // 朝向
      ctx.beginPath();
      ctx.moveTo(p.x, p.y);
      ctx.lineTo(p.x + Math.cos(p.f) * 40, p.y + Math.sin(p.f) * 40);
      ctx.strokeStyle = 'rgba(255,255,255,.6)';
      ctx.lineWidth = 4;
      ctx.stroke();
      // 血条
      const hw = 46, hp = Math.max(0, Math.min(1, p.h / 100));
      ctx.fillStyle = 'rgba(0,0,0,.5)';
      ctx.fillRect(p.x - hw / 2, p.y - 44, hw, 7);
      ctx.fillStyle = hp > 0.5 ? '#3DDC84' : hp > 0.25 ? '#FFC107' : '#FF5252';
      ctx.fillRect(p.x - hw / 2, p.y - 44, hw * hp, 7);
      // 名字
      ctx.font = '500 24px "Song Yuan", serif';
      ctx.textAlign = 'center';
      ctx.fillStyle = p.i === G.myId ? '#FFFFFF' : 'rgba(228,223,209,.85)';
      ctx.fillText(p.n, p.x, p.y - 54);
      if (p === me && G.state === 3) {
        ctx.beginPath();
        ctx.moveTo(p.x, p.y);
        ctx.lineTo(p.x + inState.ax * 70, p.y + inState.ay * 70);
        ctx.strokeStyle = 'rgba(159,191,199,.55)';
        ctx.lineWidth = 3;
        ctx.setLineDash([8, 8]);
        ctx.stroke();
        ctx.setLineDash([]);
      }
    });

    ctx.restore();
    if (!G.snap) return;
    updateHud(s);
  }

  function updateHud(s) {
    const me = myPlayer();
    $('hpText').textContent = me ? `${me.n} · ${Math.round(me.h)} HP` : '—';
    $('hpBar').style.width = me ? Math.max(0, Math.min(100, me.h)) + '%' : '0%';
    $('stateText').textContent = ST[s.state] || '—';
    let sub = '';
    if (s.state === 3) {
      sub = `${Math.floor(s.time)}s`;
      if (s.mode === 3 && me) sub += ` · 我 ${s.cap[me.i] || 0} 分`;
    } else if (s.state === 2) {
      sub = `${Math.ceil(s.countdown)}s 后开始`;
    }
    $('timeText').textContent = sub;

    const capBox = $('capBox');
    if (s.mode === 3 && s.state >= 2) {
      capBox.hidden = false;
      const list = $('capList');
      const rows = s.p.slice().sort((a, b) => (s.cap[b.i] || 0) - (s.cap[a.i] || 0)).slice(0, 6);
      list.textContent = '';
      rows.forEach((p) => {
        const li = document.createElement('li');
        if (p.i === G.myId) li.className = 'me';
        const a = document.createElement('span');
        a.textContent = p.n;
        const b = document.createElement('span');
        b.textContent = (s.cap[p.i] || 0) + ' 分';
        li.append(a, b);
        list.append(li);
      });
    } else {
      capBox.hidden = true;
    }

    const skillLeft = me ? Math.min(1, Math.max(0, me.skillCd / 10)) : 0;
    const sumLeft = me ? Math.min(1, Math.max(0, me.sumCd / 25)) : 0;
    $('btnSkill').style.setProperty('--left', (skillLeft * 100).toFixed(1) + '%');
    $('btnSkill').querySelector('.cdmask').style.background =
      `conic-gradient(rgba(11,17,18,.82) ${(skillLeft * 100).toFixed(1)}%, transparent 0)`;
    $('btnSum').querySelector('.cdmask').style.background =
      `conic-gradient(rgba(11,17,18,.82) ${(sumLeft * 100).toFixed(1)}%, transparent 0)`;
    $('btnSum').firstElementChild.textContent = SUMMONERS[me ? Math.abs(me.sum) % 4 : 0];
    fireBtn.classList.toggle('on', inState.fire);
  }

  function loop() {
    keyboardMove();
    draw();
    requestAnimationFrame(loop);
  }

  /* ---------------- 事件绑定 ---------------- */
  $('nameInput').value = localStorage.getItem('pa_name') || '';
  $('btnRefresh').addEventListener('click', loadRooms);
  $('btnReady').addEventListener('click', () => {
    if (!G.ws || G.state !== 0) return;
    const next = !G.ready;
    G.ws.send(frame(T.READY, new Uint8Array([next ? 1 : 0])));
    G.ready = next;
    $('btnReady').textContent = next ? '取消准备' : '准备';
  });
  const leaveButtons = [$('btnLeave'), $('btnLeave2')];
  leaveButtons.forEach((b) => b.addEventListener('click', () => {
    leave();
    hide('ovLobby'); hide('ovPick'); hide('ovOver');
    show('ovJoin');
    loadRooms();
  }));
  $('btnMsgOk').addEventListener('click', () => {
    hide('ovMsg');
    if (!G.joined) show('ovJoin');
  });
  $('btnAgain').addEventListener('click', () => {
    hide('ovOver');
    if (G.ws && G.joined) { G.overRows = null; show('ovLobby'); }
    else { show('ovJoin'); loadRooms(); }
  });

  window.__pa = G;   // 调试用：控制台可看连接/快照状态

  const qs = new URLSearchParams(location.search);
  const wantRoom = qs.get('room');
  loadRooms().then(() => {
    if (wantRoom) {
      const card = [...$('roomList').children].find((b) => !b.disabled && b.textContent.includes(
        wantRoom === 'arena1' ? '毒圈' : wantRoom === 'arena2' ? '无限复活' : '据点'));
      if (card) card.click();
    }
  });
  requestAnimationFrame(loop);
})();
