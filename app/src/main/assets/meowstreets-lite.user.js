// ==UserScript==
// @name         MeowStreets Lite
// @namespace    acidicloki.meowstreets
// @version      1.5.1
// @description  Strips MeowStreets down to a compact HUD, a clean nav, a command palette and hotkeys. Cosmetic only: never clicks or acts for you.
// @match        https://meowstreets.com/*
// @run-at       document-start
// @grant        GM_getValue
// @grant        GM_setValue
// @grant        GM_addStyle
// @grant        unsafeWindow
// @noframes
// ==/UserScript==

(() => {
  'use strict';

  /* ------------------------------------------------------------------ *
   *  CONFIG — edit freely                                               *
   * ------------------------------------------------------------------ */

  // Pages shown in the nav. Anything else is one keystroke away in the palette (press / or Ctrl+K).
  const CORE = [
    'Overview', 'Companion', 'Crimes', 'Cat Tree', 'Purrfessions', 'Education',
    'Heists', 'Purrse', 'Whiskers & Co.', 'Feline Bank', 'Crew', 'The Mews', 'Meowl',
  ];
  // Phone bottom bar (keep it to 5; the 6th slot is always "More").
  const MOBILE = ['Overview', 'Crimes', 'Cat Tree', 'Purrse', 'Crew'];

  // Single-key hotkeys (ignored while typing in a box).
  const HOTKEYS = {
    h: 'Overview', a: 'Companion', c: 'Crimes', g: 'Cat Tree', w: 'Purrfessions', e: 'Education',
    i: 'Purrse', m: 'Whiskers & Co.', b: 'Feline Bank', t: 'Trading', x: 'Heists',
    r: 'Crew', n: 'The Mews', l: 'Meowl', j: 'Purrgatory', k: 'The Hiss List', p: 'Players',
  };

  // Every page the game has, with its URL (taken from the game's own router).
  const PAGES = {
    'Overview': '/', 'The Mews': '/mews', 'Meowl': '/meowl', 'Forums': '/forums',
    'Crimes': '/crimes', 'Contracts': '/contracts', 'Purrfessions': '/purrfessions', 'Heists': '/heists', 'Pier Nine': '/pier-nine',
    'Cat Tree': '/cat-tree', 'Education': '/education', 'Companion': '/companion', 'Merits': '/merits',
    'Whiskers & Co.': '/whiskers', 'Purrse': '/purrse', 'Trading': '/trading', 'Feline Bank': '/feline-bank', 'Claw Street Ex': '/claw-street-ex',
    'Players': '/players', 'Your Lists': '/lists', 'Purrgatory': '/purrgatory', 'The Hiss List': '/hiss-list',
    'Crew': '/crew', 'Hideout': '/hideout', 'Cat cafe': '/cat-cafe', 'Paw Shop': '/paw-shop',
    'Cat Salon': '/salon', 'The Cat Flap': '/cat-flap', 'Guide': '/guide', 'Account': '/account',
  };
  const SHORT = {
    'Purrfessions': 'Work', 'Whiskers & Co.': 'Market', 'The Mews': 'Mews', 'The Hiss List': 'Bounties',
    'Feline Bank': 'Bank', 'Claw Street Ex': 'Stocks', 'Purrgatory': 'Jail', 'Companion': 'Pet',
    'Cat Tree': 'Gym', 'Purrse': 'Items', 'Meowl': 'Mail', 'The Cat Flap': 'Cat Flap', 'Cat Salon': 'Salon', 'Pier Nine': 'Pier',
  };

  /* ------------------------------------------------------------------ *
   *  Storage                                                            *
   * ------------------------------------------------------------------ */
  const get = (k, d) => { try { return typeof GM_getValue === 'function' ? GM_getValue(k, d) : JSON.parse(localStorage.getItem('msl:' + k)) ?? d; } catch { return d; } };
  const set = (k, v) => { try { typeof GM_setValue === 'function' ? GM_setValue(k, v) : localStorage.setItem('msl:' + k, JSON.stringify(v)); } catch {} };

  const state = {
    on: get('on', true),
    rightCol: get('rightCol', false),   // the game's right-hand widget column
    tabbar: get('tabbar', false),       // the game's own phone tab bar
    torn: get('torn', true),            // Torn-style colours
    zaps: get('zaps', {}),              // { pageKey: [selector, ...] }
    zapMode: false,
  };
  const save = () => { set('on', state.on); set('rightCol', state.rightCol); set('tabbar', state.tabbar); set('torn', state.torn); set('zaps', state.zaps); };

  /* ------------------------------------------------------------------ *
   *  Styles                                                             *
   * ------------------------------------------------------------------ */
  const CSS = `
  html.msl-on { --rail-width: 0px; --ms-page-tile: none !important; }
  html.msl-on :root, html.msl-on body { background-image: none !important; }
  html.msl-on .app > .sidebar,
  html.msl-on .workspace > .topbar,
  html.msl-on .vstrip, html.msl-on .vscrim,
  html.msl-on .sidebar-social, html.msl-on .topbar-discord { display: none !important; }
  html.msl-on:not(.msl-tabbar) .tabbar { display: none !important; }
  html.msl-on:not(.msl-right) .right-column > :not(.chat-panel) { display: none !important; }
  html.msl-on:not(.msl-right) .right-column { display: block !important; height: 0; margin: 0; padding: 0; overflow: visible; }
  html.msl-on:not(.msl-right) .content-grid { grid-template-columns: minmax(0,1fr) !important; }

  html.msl-on .app { display: block !important; }
  html.msl-on .workspace { margin: 0 0 0 var(--msl-nav, 168px) !important; width: auto !important; padding-top: var(--msl-hud-h, 58px); }
  /* full-width content; only <main> is capped, never the game's inner grid items (that collapsed them) */
  html.msl-on main { box-sizing: border-box; width: 100%; max-width: 1200px; margin-inline: auto; }
  html.msl-on .content-grid, html.msl-on .main-content { width: 100% !important; max-width: none !important; margin-inline: 0 !important; justify-self: stretch !important; }
  html.msl-on:not(.msl-right) .content-grid { display: block !important; }

  /* Overview: remove the live street scene (the cat viewer) */
  html.msl-on .oc-frame, html.msl-on .oc-scene { display: none !important; }
  html.msl-on .oc-panel:not(:has(> :not(.oc-frame))) { display: none !important; }
  /* Overview: companion card (the pet used to live inside the street scene we hide) */
  #msl-pet { display: flex; align-items: center; gap: 12px; margin: 0 0 12px; padding: 12px 14px; border-radius: var(--radius-card, 8px);
    background: var(--ms-tarmac, #262b26); border: 1px solid var(--ms-line, #333); color: var(--ms-bone, #ddd); font: 14px/1.35 var(--font-body, system-ui); }
  #msl-pet.is-due { border-color: var(--ms-lime, #8dbf3b); box-shadow: inset 4px 0 0 var(--ms-lime, #8dbf3b); }
  #msl-pet .pi { font-size: 30px; line-height: 1; }
  #msl-pet .pt { flex: 1; min-width: 0; }
  #msl-pet .pt b { display: block; font-size: 15px; }
  #msl-pet .pt span { color: var(--ms-smoke, #999); }
  #msl-pet.is-due .pt span { color: var(--ms-lime, #8dbf3b); }
  #msl-pet button { all: unset; cursor: pointer; padding: 9px 12px; border-radius: var(--radius-control, 6px); font-weight: 700; white-space: nowrap;
    background: var(--ms-lime, #8dbf3b); color: #111; }
  #msl-hud [hidden], #msl-nav [hidden], #msl-jobs [hidden] { display: none !important; }
  #msl-hud .chip.job { order: 10; text-align: left; white-space: normal; }
  /* Crew job / heist: always say whether you're in one */
  #msl-hud .chip.job { cursor: pointer; font: inherit; color: inherit; border: 1px solid var(--msl-accent, #8dbf3b); background: rgba(141,191,59,.12); }
  #msl-hud .chip.job.is-run { border-color: var(--ms-gold, #f0b429); background: rgba(240,180,41,.12); }
  #msl-hud .chip.job.is-warn { border-color: var(--ms-red, #e0473f); background: rgba(224,71,63,.14); }
  #msl-jobs { margin: 0 0 12px; display: grid; gap: 8px; font: 14px/1.4 var(--font-body, system-ui); color: var(--ms-bone, #ddd); }
  #msl-jobs .jb { padding: 12px 14px; border-radius: var(--radius-card, 8px); background: var(--ms-tarmac, #262626); border: 1px solid var(--ms-line, #333); }
  #msl-jobs .jb.is-in { border-color: var(--msl-accent, #8dbf3b); box-shadow: inset 4px 0 0 var(--msl-accent, #8dbf3b); }
  #msl-jobs .jb.is-run { border-color: var(--ms-gold, #f0b429); box-shadow: inset 4px 0 0 var(--ms-gold, #f0b429); }
  #msl-jobs .jh { display: flex; gap: 8px; align-items: baseline; flex-wrap: wrap; }
  #msl-jobs .jh b { font-size: 15px; }
  #msl-jobs .jh em { font-style: normal; color: var(--ms-smoke, #999); margin-left: auto; }
  #msl-jobs .jl { color: var(--ms-smoke, #999); margin-top: 2px; }
  #msl-jobs .jl.you { color: var(--ms-bone, #ddd); }
  #msl-jobs .jl.warn { color: var(--ms-red, #e0473f); font-weight: 700; }
  #msl-jobs ul { list-style: none; margin: 8px 0 0; padding: 0; display: grid; gap: 4px; }
  #msl-jobs li { display: flex; gap: 8px; font-size: 13px; }
  #msl-jobs li span { color: var(--ms-smoke, #999); min-width: 96px; }
  #msl-jobs li.me { color: var(--msl-accent, #8dbf3b); font-weight: 700; }
  #msl-jobs li .ok { margin-left: auto; color: var(--msl-accent, #8dbf3b); } #msl-jobs li .no { margin-left: auto; color: var(--ms-red, #e0473f); }
  #msl-jobs button { all: unset; cursor: pointer; margin-top: 8px; color: var(--msl-accent, #8dbf3b); font-weight: 700; }
  /* Crimes: remove the walkable street picture (district tabs + crime list stay) */
  html.msl-on .cs-scene { display: none !important; }

  /* ---------- Torn-style palette (overrides the game's own colour variables) ---------- */
  html.msl-on.msl-torn {
    --ms-asphalt: #191919; --ms-tarmac: #262626; --ms-slate: #333333; --ms-ink: #0f0f0f; --ms-concrete: #666666;
    --ms-bone: #dddddd; --ms-smoke: #9a9a9a;
    --ms-line: rgba(255,255,255,.10); --ms-line-strong: rgba(255,255,255,.28);
    --ms-raise: rgba(255,255,255,.04); --ms-raise-2: rgba(255,255,255,.08); --ms-raise-3: rgba(255,255,255,.12);
    --ms-scrim: rgba(0,0,0,.75);
    --ms-lime: #8dbf3b; --ms-lime-light: #b3dd6c; --ms-lime-deep: #4f6d1d; --ms-lime-line: rgba(141,191,59,.5); --ms-lime-tint: rgba(141,191,59,.13);
    --ms-red: #e0473f; --ms-red-deep: #c4372f; --ms-red-line: rgba(224,71,63,.55); --ms-red-tint: rgba(224,71,63,.14);
    --ms-gold: #f0b429; --ms-gold-line: rgba(240,180,41,.5); --ms-gold-tint: rgba(240,180,41,.13);
    --ms-blue: #5aa3e6; --ms-blue-line: rgba(90,163,230,.5); --ms-blue-tint: rgba(90,163,230,.14);
    --font-display: Arial, "Helvetica Neue", Helvetica, sans-serif; --font-body: Arial, "Helvetica Neue", Helvetica, sans-serif;
    --radius-card: 5px; --radius-control: 4px;
    --msl-bg: #191919; --msl-bar: #222222; --msl-line: #3a3a3a; --msl-head: linear-gradient(#4a4a4a, #333333); --msl-accent: #8dbf3b;
  }
  html.msl-on.msl-torn body { background: #191919 !important; }
  html.msl-on.msl-torn .panel { border-color: #3a3a3a; box-shadow: 0 1px 0 rgba(0,0,0,.4); }
  /* Torn's grey gradient title strips */
  html.msl-on.msl-torn :is(.cs-bar, .ch-top, .chat-panel .section-title, .chat-dock-head) { background: var(--msl-head); border-bottom: 1px solid #222; }
  html.msl-on.msl-torn main :is(h1,h2,h3) { letter-spacing: 0; }
  html.msl-on.msl-torn main a:not([class]) { color: var(--ms-blue); }

  /* ---------- Chat, docked bottom-right like Torn ---------- */
  /* the game's page-in animation on <main> pins 'fixed' children to <main>; switch it off so chat docks to the screen */
  html.msl-on main { animation: none !important; transform: none !important; translate: none !important; }
  html.msl-on .right-column > .chat-panel {
    position: fixed; top: auto !important; right: 12px; bottom: 0; z-index: 45; width: 340px; max-height: 65vh; margin: 0 !important;
    display: flex; flex-direction: column; border-radius: 5px 5px 0 0; border-bottom: 0; box-shadow: 0 -4px 18px rgba(0,0,0,.55);
  }
  html.msl-on .right-column > .chat-panel.is-folded { width: 220px; }
  html.msl-on .chat-panel .ch-top { min-height: 34px; padding: 0 6px 0 10px; display: flex; align-items: center; gap: 6px; cursor: pointer; user-select: none; }
  html.msl-on .chat-panel .ch-top h3 { flex: 1; font-size: 13px; font-weight: 700; }
  html.msl-on .chat-panel .ch-top button { min-height: 0 !important; padding: 4px !important; }
  html.msl-on .chat-panel > :not(.ch-top) { min-height: 0; overflow: auto; }
  /* phone: the game's own chat dock, lifted above our bottom bar */
  html.msl-on .dock { bottom: calc(var(--msl-tab, 74px) + env(safe-area-inset-bottom)) !important; z-index: 42 !important; }
  html.msl-on .chat-dock { border-radius: 5px 5px 0 0 !important; }
  html.msl-on .chat-dock[data-state=collapsed]:not([data-form=bubble]) { left: 0 !important; right: 0 !important; bottom: 100% !important; border-radius: 0 !important; }

  /* density: tighten the game's spacing scale */
  html.msl-on.msl-dense {
    --space-3: 8px; --space-4: 10px; --space-5: 12px; --space-6: 14px; --space-7: 18px; --space-8: 22px; --space-9: 28px;
    --text-base: 14px; --text-lg: 15px; --text-xl: 16px; --text-2xl: 18px; --text-3xl: 20px; --text-4xl: 22px; --text-5xl: 24px; --text-6xl: 26px;
    --radius-card: 10px; --radius-control: 8px;
  }

  /* ---------- HUD ---------- */
  #msl-hud { position: fixed; top: 0; left: var(--msl-nav,168px); right: 0; height: 58px; z-index: 40;
    display: flex; align-items: center; gap: 14px; padding: 0 12px; overflow-x: auto; scrollbar-width: none;
    background: var(--msl-bar, #151915ee); backdrop-filter: blur(6px); border-bottom: 1px solid var(--msl-line, #2c332c);
    font: 600 13px/1 "IBM Plex Sans", system-ui, sans-serif; color: #e8e6dc; font-variant-numeric: tabular-nums; }
  #msl-hud .b { display: flex; flex-direction: column; gap: 6px; min-width: 130px; font-size: 14px; }
  #msl-hud .b .t { display: flex; justify-content: space-between; gap: 6px; white-space: nowrap; }
  #msl-hud .b .t small { color: #9aa39a; font-weight: 500; }
  #msl-hud .bar { height: 10px; border-radius: 5px; background: #2c332c; overflow: hidden; }
  #msl-hud .bar i { display: block; height: 100%; width: 0; }
  #msl-hud .lime i { background: var(--msl-accent, #b6e35a) } #msl-hud .red i { background: #ff6b5b }
  #msl-hud .blue i { background: #5bb3ff } #msl-hud .gold i { background: #f2c14e }
  #msl-hud .full .t b { color: #b6e35a } #msl-hud .low .t b { color: #ff8a7d }
  #msl-hud .chip { padding: 5px 8px; border-radius: 6px; background: #222822; white-space: nowrap; }
  #msl-hud .chip.bad { background: #5a1f1a; color: #ffd2cc }
  #msl-hud .sp { flex: 1 }
  #msl-hud button { all: unset; cursor: pointer; padding: 5px 8px; border-radius: 6px; background: #222822; }
  #msl-hud button:hover { background: #2f372f }

  /* ---------- Nav ---------- */
  #msl-nav { position: fixed; inset: 0 auto 0 0; width: var(--msl-nav,168px); z-index: 41; overflow-y: auto;
    background: var(--msl-bar, #111411); border-right: 1px solid var(--msl-line, #2c332c); padding: 8px 6px; box-sizing: border-box;
    font: 500 13px/1 "IBM Plex Sans", system-ui, sans-serif; }
  #msl-nav .logo { font: 700 14px/1 Poppins, system-ui; color: var(--msl-accent, #b6e35a); padding: 8px 8px 12px; }
  #msl-nav a { display: flex; align-items: center; gap: 8px; padding: 8px; border-radius: 6px; color: #cfd3c8; text-decoration: none; }
  #msl-nav a:hover { background: rgba(255,255,255,.06) } #msl-nav a.on { background: var(--msl-head, #263026); color: #fff; box-shadow: inset 3px 0 0 var(--msl-accent, #b6e35a); }
  #msl-nav a kbd { margin-left: auto; font: 10px/1 ui-monospace, monospace; color: #6e776e; }
  .msl-badge { margin-left: auto; min-width: 16px; padding: 2px 5px; border-radius: 9px; background: #ff6b5b; color: #fff; font: 700 10px/12px system-ui; text-align: center; }
  #msl-nav a .msl-badge + kbd { margin-left: 4px }
  #msl-nav .more { margin-top: 6px; color: #8e978e; }

  /* ---------- Palette ---------- */
  #msl-pal { position: fixed; inset: 0; z-index: 9999; background: #000a; display: none; align-items: flex-start; justify-content: center; padding-top: 12vh; }
  #msl-pal.open { display: flex }
  #msl-pal .box { width: min(520px, 92vw); background: var(--msl-bar, #161a16); border: 1px solid var(--msl-line, #333b33); border-radius: 12px; overflow: hidden; font: 14px system-ui; }
  #msl-pal input { width: 100%; box-sizing: border-box; padding: 14px 16px; border: 0; outline: 0; background: #1d221d; color: #fff; font-size: 16px; }
  #msl-pal ul { list-style: none; margin: 0; padding: 6px; max-height: 50vh; overflow: auto; }
  #msl-pal li { padding: 9px 10px; border-radius: 6px; color: #d4d8cc; cursor: pointer; display: flex; gap: 8px; }
  #msl-pal li.sel { background: #2a332a; color: #fff } #msl-pal li small { margin-left: auto; color: #7d867d }

  /* ---------- Zap mode ---------- */
  html.msl-zap main * { cursor: crosshair !important; }
  .msl-zap-hover { outline: 2px dashed #ff6b5b !important; outline-offset: 2px; }
  #msl-toast { position: fixed; bottom: 16px; left: 50%; transform: translateX(-50%); z-index: 9999; background: #222822; color: #fff;
    padding: 10px 14px; border-radius: 8px; font: 13px system-ui; box-shadow: 0 6px 20px #0008; display: none; }

  /* ---------- Phone ---------- */
  @media (max-width: 760px) {
    html.msl-on { --msl-nav: 0px; }
    #msl-nav { inset: auto 0 0 0; width: auto; height: calc(var(--msl-tab, 74px) + env(safe-area-inset-bottom)); display: grid;
      grid-template-columns: repeat(6, 1fr); padding: 0 0 env(safe-area-inset-bottom); border: 0; border-top: 1px solid #2c332c; overflow: visible; }
    #msl-nav .logo, #msl-nav .desk, #msl-nav kbd { display: none !important; }
    #msl-nav a { flex-direction: column; justify-content: center; gap: 5px; font-size: 12.5px; font-weight: 600; padding: 4px 2px; border-radius: 0; position: relative; }
    #msl-nav a .msl-badge { position: absolute; top: 4px; right: 18%; margin: 0; }
    #msl-nav a .ic { font-size: 28px; line-height: 1; }
    #msl-nav a .msl-badge { top: 6px; right: 22%; font-size: 11px; min-width: 18px; }
    #msl-nav a.on { box-shadow: inset 0 3px 0 var(--msl-accent, #b6e35a); }
    html.msl-on .workspace { margin: 0 !important; padding-bottom: 132px; }
    html.msl-on .right-column > .chat-panel { right: 0; left: 0; width: auto !important; bottom: calc(var(--msl-tab, 74px) + env(safe-area-inset-bottom)); max-height: 60vh; border-radius: 0; }
    #msl-nav a { padding: 4px 2px !important; }
    html.msl-on .workspace { padding-top: var(--msl-hud-h, 96px); }
    #msl-hud { left: 0; height: auto; display: grid; grid-template-columns: repeat(4, minmax(0,1fr)); gap: 6px 8px; padding: 6px 8px; overflow: visible; }
    #msl-hud .b { min-width: 0; font-size: 13px; gap: 5px; } #msl-hud .bar { height: 12px; border-radius: 6px; }
    #msl-hud .b .t { flex-direction: column; gap: 2px; align-items: flex-start; }
    #msl-hud .b .t span { font-size: 11px; font-weight: 500; color: #aab3a6; text-transform: uppercase; letter-spacing: .04em; }
    #msl-hud .b .t b { font-size: 16px; } #msl-hud .hide-sm, #msl-hud .sp { display: none; }
    #msl-hud .chip[data-k=cash] { grid-column: span 2; order: -2; text-align: center; }
    #msl-hud button:not(.job) { order: -1; text-align: center; justify-self: stretch; }
    #msl-hud .chip.bad, #msl-hud .chip.job { grid-column: 1 / -1; }
  }
  @media (min-width: 761px) { #msl-nav { display: block !important; } #msl-nav .mob { display: none !important; } }
  /* the game styles every <nav>/<a>; keep ours compact */
  #msl-nav a { min-height: 0 !important; margin: 0 !important; line-height: 1.2 !important; padding: 7px 8px; }
  `;

  /* ------------------------------------------------------------------ *
   *  Helpers                                                            *
   * ------------------------------------------------------------------ */
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const el = (tag, attrs = {}, html = '') => { const n = document.createElement(tag); Object.assign(n, attrs); if (html) n.innerHTML = html; return n; };
  const txt = n => (n?.textContent || '').trim();
  const typing = e => { const t = e.target; return t && (t.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName)); };
  const ICON = {
    'Companion': '🐾',
    'Overview': '⌂', 'Crimes': '🗝', 'Cat Tree': '🏋', 'Purrfessions': '💼', 'Education': '🎓', 'Heists': '🎯',
    'Purrse': '🎒', 'Whiskers & Co.': '🛒', 'Feline Bank': '🏦', 'Crew': '👥', 'The Mews': '🔔', 'Meowl': '✉',
  };

  let toastT;
  const toast = msg => { const t = $('#msl-toast'); if (!t) return; t.textContent = msg; t.style.display = 'block'; clearTimeout(toastT); toastT = setTimeout(() => (t.style.display = 'none'), 2200); };

  const currentPage = () => {
    const seg = '/' + (location.pathname.split('/')[1] || '');
    return Object.keys(PAGES).find(k => PAGES[k] === seg) || (seg === '/' ? 'Overview' : seg.slice(1));
  };

  // Navigate the same way the game does: click its own (hidden) nav link, so its router handles it.
  // Falls back to pushState + popstate, which the game's router also listens for.
  function go(name) {
    const path = PAGES[name] || name;
    const real = $(`.side-nav a[href="${CSS_ESC(path)}"]`);
    if (real) { real.click(); }
    else if (location.pathname !== path) { history.pushState(null, '', path); dispatchEvent(new PopStateEvent('popstate')); scrollTo(0, 0); }
    closePalette();
  }
  const CSS_ESC = s => (window.CSS && window.CSS.escape ? window.CSS.escape(s) : s.replace(/"/g, '\\"'));

  // Badge text the game shows on a nav entry (unread mews, wages ready, etc.).
  function badgeFor(name) {
    const a = $(`.side-nav a[href="${CSS_ESC(PAGES[name] || '')}"]`);
    if (!a) return '';
    const extra = [...a.children].filter(c => c.tagName.toLowerCase() !== 'svg');
    if (!extra.length) return '';
    const visible = extra.map(c => { const k = c.cloneNode(true); k.querySelectorAll('.sr-only').forEach(x => x.remove()); return k.classList?.contains('sr-only') ? '' : k.textContent; }).join(' ').trim();
    const num = (visible || extra.map(txt).join(' ')).match(/\d[\d,]*\+?/);
    return num ? num[0] : (visible && visible.length <= 3 ? visible : '•');
  }

  /* ------------------------------------------------------------------ *
   *  HUD — mirrors the game's own (hidden) vitals, so no extra requests *
   * ------------------------------------------------------------------ */
  const BARS = [
    ['energy', 'lime', 'ms-energy', 'Energy'],
    ['nerve', 'red', 'ms-nerve', 'Nerve'],
    ['health', 'blue', 'ms-life', 'Life'],
    ['happiness', 'gold', 'ms-happy', 'Happy'],
  ];

  function buildHud() {
    const hud = el('div', { id: 'msl-hud' });
    hud.innerHTML =
      `<div class="chip" data-k="cash" title="Cash on hand / banked">$—</div>` +
      BARS.map(([k, c, , label]) => `<div class="b ${c}" data-k="${k}"><div class="t"><span>${label}</span><b>—</b></div><div class="bar"><i></i></div><small class="eta"></small></div>`).join('') +
      `<div class="chip hide-sm" data-k="lvl">Lv —</div><div class="chip bad" data-k="status" hidden></div><div class="chip hide-sm" data-k="chain" hidden></div>` +
      `<button class="chip job" data-k="job" data-go="crew" hidden></button><button class="chip job" data-k="heist" data-go="heist" hidden></button>` +
      `<div class="sp"></div><span class="chip hide-sm" data-k="clock"></span>` +
      `<button data-a="pal" title="Go to… (/ or Ctrl+K)">⌕</button><button data-a="menu" title="Lite settings">⚙</button>`;
    hud.addEventListener('click', e => {
      const g = e.target.closest('[data-go]')?.dataset.go;
      if (g) return g === 'crew' ? goCrewJobs() : go('Heists');
      const a = e.target.closest('button')?.dataset.a;
      if (a === 'pal') openPalette();
      if (a === 'menu') openMenu();
    });
    return hud;
  }

  function readPool(icon) {
    // Prefer the desktop rail (.rail-vitals); fall back to the phone panel (.vpanel).
    for (const scope of ['.rail-vitals', '.vpanel']) {
      const use = $(`${scope} .pool use[href="#${icon}"]`);
      const pool = use?.closest('.pool');
      if (pool) {
        return {
          v: txt($('.pool-value', pool)),
          cap: txt($('.pool-cap', pool)).replace(/[\/\s]/g, ''),
          foot: txt($('.pool-foot', pool)),
          full: pool.classList.contains('is-full'),
          low: pool.classList.contains('is-low'),
          vet: pool.classList.contains('is-vet'),
          pct: parseFloat($('.segs', pool)?.getAttribute('aria-valuenow')) / parseFloat($('.segs', pool)?.getAttribute('aria-valuemax')),
        };
      }
    }
    return null;
  }

  function updateHud() {
    const hud = $('#msl-hud'); if (!hud) return;
    const cash = $('.rv-cash-value') || $('.vp-cash-v');
    const bank = $('.rv-bank') || $('.vp-bank');
    if (cash) $('[data-k=cash]', hud).textContent = `${txt(cash).replace(/^Cash on hand\s*/i, '')}  ·  ${txt(bank).replace(/\s*banked/i, '')} bank`;

    for (const [k, , icon] of BARS) {
      const p = readPool(icon), box = $(`[data-k=${k}]`, hud);
      if (!p || !box) continue;
      $('b', box).textContent = `${p.v}/${p.cap}`;
      const pct = isFinite(p.pct) ? p.pct : (parseFloat(p.v.replace(/,/g, '')) / parseFloat(p.cap.replace(/,/g, '')));
      $('i', box).style.width = `${Math.max(0, Math.min(1, pct || 0)) * 100}%`;
      box.classList.toggle('full', p.full); box.classList.toggle('low', p.low);
      box.title = p.foot;
      $('.eta', box).textContent = '';
      $('.t span', box).title = p.foot;
    }

    const lvl = txt($('.vp-xp strong'));
    const pctTo = txt($('.vp-xp > span:last-child'));
    if (lvl) $('[data-k=lvl]', hud).textContent = `${lvl.replace('Level', 'Lv')}${pctTo ? ' · ' + pctTo.replace(/ to level \d+/, '') : ''}`;

    const app = $('.app'), st = $('[data-k=status]', hud);
    const bad = app?.classList.contains('is-jailed') ? 'In Purrgatory' : app?.classList.contains('is-hospitalised') ? 'At the vet' : '';
    st.hidden = !bad; st.textContent = bad;

    const fuse = $('.cn-fuses'), ch = $('[data-k=chain]', hud);
    ch.hidden = !fuse; if (fuse) ch.textContent = '⛓ ' + (fuse.querySelector('a')?.getAttribute('aria-label')?.replace(/\. Open the crew desk$/, '') || txt(fuse));

    const clock = $('.topbar-clock'); if (clock) $('[data-k=clock]', hud).textContent = txt(clock);
  }

  /* ------------------------------------------------------------------ *
   *  Nav                                                                *
   * ------------------------------------------------------------------ */
  function buildNav() {
    const keyOf = Object.fromEntries(Object.entries(HOTKEYS).map(([k, v]) => [v, k]));
    const nav = el('nav', { id: 'msl-nav' });
    nav.appendChild(el('div', { className: 'logo desk' }, 'MeowStreets <span style="color:#6e776e;font-weight:500">lite</span>'));
    for (const name of CORE) {
      const a = el('a', { href: PAGES[name] || '#', className: 'desk' });
      a.dataset.page = name;
      a.innerHTML = `<span class="ic">${ICON[name] || '·'}</span><span>${SHORT[name] || name}</span><span class="msl-badge" hidden></span>${keyOf[name] ? `<kbd>${keyOf[name]}</kbd>` : ''}`;
      nav.appendChild(a);
    }
    for (const name of MOBILE) {
      const a = el('a', { href: PAGES[name] || '#', className: 'mob' });
      a.dataset.page = name;
      a.innerHTML = `<span class="ic">${ICON[name] || '·'}</span><span>${SHORT[name] || name}</span><span class="msl-badge" hidden></span>`;
      nav.appendChild(a);
    }
    const more = el('a', { href: '#', className: 'more' }, '<span class="ic">⋯</span><span>More</span><kbd>/</kbd>');
    more.dataset.more = '1';
    nav.appendChild(more);

    nav.addEventListener('click', e => {
      const a = e.target.closest('a'); if (!a) return;
      if (e.ctrlKey || e.metaKey || e.shiftKey || e.button === 1) return; // let new-tab clicks through
      e.preventDefault();
      if (a.dataset.more) openPalette(); else go(a.dataset.page);
    });
    return nav;
  }

  // Mirrors the game's own (hidden) pet sprite + tag from the street scene into a visible card.
  /* ---------- Live game state, read from the page's own memory (no extra requests) ---------- */
  const pageEl = e => (e && e.wrappedJSObject) || e; // Firefox userscript sandbox → page object
  let stateCache = { at: 0, data: null };
  function gameState() {
    if (Date.now() - stateCache.at < 1000) return stateCache.data;
    stateCache.at = Date.now();
    let found = null;
    try {
      const root = pageEl(document.getElementById('root'));
      const key = root && Object.keys(root).find(k => k.startsWith('__reactContainer$'));
      const host = key && root[key];
      const stack = host ? [host.stateNode?.current || host] : [];
      let n = 0;
      while (stack.length && n++ < 8000) {
        const f = stack.pop();
        const d = f.memoizedProps && f.memoizedProps.data;
        if (d && d.player && Array.isArray(d.heists)) { found = d; break; }
        if (f.sibling) stack.push(f.sibling);
        if (f.child) stack.push(f.child);
      }
    } catch { found = null; }
    stateCache.data = found;
    return found;
  }

  const dur = ms => {
    if (!(ms > 0)) return 'now';
    const s = Math.ceil(ms / 1000), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
    return h >= 24 ? `${Math.floor(h / 24)}d ${h % 24}h` : h ? `${h}h ${String(m).padStart(2, '0')}m` : m ? `${m}m ${String(s % 60).padStart(2, '0')}s` : `${s % 60}s`;
  };
  const esc = v => String(v ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

  // What crew job / public heist you're in right now, in plain words.
  function myJobs(d) {
    if (!d) return null;
    const me = d.player?.id, now = Date.now();
    const out = { crew: null, heist: null, inCrew: !!d.crew };
    const jobs = d.crewJobs || [];
    const job = jobs.find(j => j.id === d.activeJobId && j.id != null)
      || jobs.find(j => (j.status === 'planning' || j.status === 'running') && (j.members || []).some(m => m.user_id === me));
    if (job) {
      const tier = (d.crewJobTiers || []).find(t => t.tier === job.tier) || {};
      const members = job.members || [];
      const max = job.maxMembers || tier.maxMembers || members.length;
      const mine = members.find(m => m.user_id === me);
      const title = r => (d.crewJobRoleTitle && d.crewJobRoleTitle[r]) || r || 'Seat';
      const ready = members.filter(m => m.ready).length;
      const running = job.status === 'running';
      out.crew = {
        name: job.name || tier.name || 'Crew job', tier: job.tier, running,
        chip: running ? `🧰 Crew job: ${job.name || 'out'} · back in ${dur(job.ends_at - now)}`
          : `🧰 Crew job: ${members.length}/${max} seats · ${ready} ready · ${dur(job.expires_at - now)} left`,
        when: running ? `back in ${dur(job.ends_at - now)}` : `scrapped in ${dur(job.expires_at - now)} unless it launches`,
        status: running ? 'Out on the job now' : `Planning · ${members.length} of ${max} seats taken · ${ready} of ${members.length} ready`,
        you: mine ? `Your seat: ${title(mine.role)}` + (running ? '' : mine.ready ? ' · you are ready' : '') : '',
        warn: !running && mine && !mine.ready ? 'You are not marked ready yet. Open the Jobs tab and tap Mark ready.' : '',
        seats: members.map(m => ({ seat: title(m.role), name: m.name, me: m.user_id === me, ready: running ? null : !!m.ready })),
        free: running ? 0 : Math.max(0, max - members.length),
      };
    }
    const h = (d.heists || []).find(x => x.id === d.activeHeistId && x.id != null);
    if (h) {
      const roles = d.roles || [];
      const roleName = id => roles.find(r => r.id === id)?.name || id || 'Role';
      const members = h.members || [];
      const mine = members.find(m => m.user_id === me);
      const missing = roles.filter(r => !members.some(m => m.role === r.id)).map(r => r.name);
      const running = h.status === 'running';
      out.heist = {
        name: h.name || 'Heist', running,
        chip: running ? `🎯 Heist: ${h.name || 'underway'} · underway${h.ends_at ? ' · back in ' + dur(h.ends_at - now) : ''}`
          : `🎯 Heist: ${members.length}/${roles.length || 3} · ${h.expires_at ? 'closes in ' + dur(h.expires_at - now) : 'recruiting'}`,
        status: running ? 'Underway. Wait for the clowder to come back.' : `Recruiting · ${members.length} of ${roles.length || 3} roles filled`,
        when: running ? (h.ends_at ? `back in ${dur(h.ends_at - now)}` : '') : (h.expires_at ? `closes in ${dur(h.expires_at - now)}` : ''),
        you: mine ? `Your role: ${roleName(mine.role)}` : '',
        warn: !running && missing.length ? `Still needs: ${missing.join(', ')}` : '',
        seats: members.map(m => ({ seat: roleName(m.role), name: m.name, me: m.user_id === me, ready: null })),
        free: 0,
      };
    }
    return out;
  }

  function goCrewJobs() {
    try { sessionStorage.setItem('ms:crew-tab', 'jobs'); } catch {}
    go('Crew');
  }

  function updateJobs() {
    const hud = $('#msl-hud'); if (!hud) return;
    const j = state.on ? myJobs(gameState()) : null;
    for (const [k, info] of [['job', j?.crew], ['heist', j?.heist]]) {
      const chip = $(`[data-k=${k}]`, hud);
      if (!chip) continue;
      chip.hidden = !info;
      if (info) {
        if (chip.textContent !== info.chip) chip.textContent = info.chip;
        chip.classList.toggle('is-run', !!info.running);
        chip.classList.toggle('is-warn', !!info.warn && k === 'job');
        chip.title = [info.status, info.you, info.warn].filter(Boolean).join('\n');
      }
    }
    document.documentElement.style.setProperty('--msl-hud-h', hud.offsetHeight + 'px');

    // Status panel on Overview, Crew and Heists
    const page = currentPage();
    const show = j && ['Overview', 'Crew', 'Heists'].includes(page);
    let box = document.getElementById('msl-jobs');
    const grid = show ? $('.content-grid') : null;
    if (!grid) { box?.remove(); return; }
    const block = (info, kind) => {
      if (!info) return '';
      const cls = info.running ? 'is-run' : 'is-in';
      return `<div class="jb ${cls}"><div class="jh"><b>${kind === 'crew' ? '🧰 Crew job' : '🎯 Public heist'}: ${esc(info.name)}</b><em>${esc(info.when)}</em></div>
        <div class="jl">${esc(info.status)}</div>${info.you ? `<div class="jl you">${esc(info.you)}</div>` : ''}${info.warn ? `<div class="jl warn">${esc(info.warn)}</div>` : ''}
        <ul>${info.seats.map(m => `<li class="${m.me ? 'me' : ''}"><span>${esc(m.seat)}</span>${esc(m.name)}${m.me ? ' (you)' : ''}${m.ready === null ? '' : m.ready ? '<i class="ok">ready</i>' : '<i class="no">not ready</i>'}</li>`).join('')}
        ${info.free ? `<li><span>${info.free} free seat${info.free > 1 ? 's' : ''}</span>waiting for cats</li>` : ''}</ul>
        <button type="button" data-go="${kind}">${kind === 'crew' ? 'Open crew jobs ›' : 'Open Heists ›'}</button></div>`;
    };
    let html = block(j.crew, 'crew') + block(j.heist, 'heist');
    if (!html) {
      if (page === 'Overview') { box?.remove(); return; } // stay quiet on the home page when idle
      html = `<div class="jb"><div class="jh"><b>You're not in a crew job or a heist right now.</b></div><div class="jl">${j.inCrew ? 'Join a seat from Crew → Jobs, or a clowder on the Heists page.' : 'You are not in a crew. Public heists are on the Heists page.'}</div></div>`;
    }
    if (!box) {
      box = el('div', { id: 'msl-jobs' });
      box.addEventListener('click', e => { const b = e.target.closest('[data-go]'); if (b) b.dataset.go === 'crew' ? goCrewJobs() : go('Heists'); });
    }
    if (box.nextElementSibling !== grid) grid.parentElement.insertBefore(box, grid);
    if (box._html !== html) { box._html = html; box.innerHTML = html; }
  }

  function updatePet() {
    const card = document.getElementById('msl-pet');
    const oc = currentPage() === 'Overview' && state.on ? $('.oc') : null;
    if (!oc) { card?.remove(); return; }
    let title = 'Companion', line, tag = '';
    const d = gameState();
    if (d && 'companion' in d) {
      const p = d.companion, nm = p?.name || 'Your companion';
      if (!p) { title = 'No companion yet'; line = 'Adopt one on the Companion page. It brings back finds and bonuses.'; }
      else if (p.back) { tag = 'back'; title = `${nm} is back`; line = 'With something in the bag. Open it to see what it found.'; }
      else if (p.out) { title = `${nm} is out on an errand`; line = 'It will come back with a find.'; }
      else if (p.hungry) { tag = 'hungry'; title = `${nm} is hungry`; line = 'It has not eaten today. Feed it to keep its loyalty up.'; }
      else { title = `${nm} is home`; line = 'Fed and happy. Play, groom or send it on an errand.'; }
    } else {
      // fallback: the pet sprite hidden in the street scene
      const link = $('.oc-pet a[aria-label^="Companion"]');
      tag = txt($('.oc-pet .oc-tagbtn'));
      const said = (link?.getAttribute('aria-label') || '').replace(/^Companion:\s*/, '');
      if (link) {
        if (tag) { title = tag; line = said; }
        else { title = said || 'Companion'; line = 'Home and happy. Feed, play or send it on an errand.'; }
      } else line = 'Not at home right now.';
    }
    let c = card;
    if (!c) {
      c = el('div', { id: 'msl-pet' }, '<span class="pi">🐾</span><div class="pt"><b></b><span></span></div><button type="button">Open</button>');
      c.querySelector('button').addEventListener('click', () => go('Companion'));
    }
    if (c.nextElementSibling !== oc) oc.parentElement.insertBefore(c, oc);
    c.classList.toggle('is-due', !!tag);
    $('.pt b', c).textContent = title;
    $('.pt span', c).textContent = line;
  }

  function updateNav() {
    const cur = currentPage();
    for (const a of $$('#msl-nav a[data-page]')) {
      a.classList.toggle('on', a.dataset.page === cur);
      const b = badgeFor(a.dataset.page), bEl = $('.msl-badge', a);
      bEl.hidden = !b; bEl.textContent = b;
    }
  }

  /* ------------------------------------------------------------------ *
   *  Command palette                                                    *
   * ------------------------------------------------------------------ */
  let palSel = 0, palItems = [];
  function buildPalette() {
    const pal = el('div', { id: 'msl-pal' }, `<div class="box"><input placeholder="Go to…  (type a page, Enter to open, Esc to close)" spellcheck="false"><ul></ul></div>`);
    pal.addEventListener('click', e => { if (e.target === pal) closePalette(); const li = e.target.closest('li'); if (li) go(li.dataset.page); });
    $('input', pal).addEventListener('input', renderPalette);
    $('input', pal).addEventListener('keydown', e => {
      if (e.key === 'ArrowDown') { palSel = Math.min(palSel + 1, palItems.length - 1); renderPalette(true); e.preventDefault(); }
      if (e.key === 'ArrowUp') { palSel = Math.max(palSel - 1, 0); renderPalette(true); e.preventDefault(); }
      if (e.key === 'Enter' && palItems[palSel]) go(palItems[palSel]);
      if (e.key === 'Escape') closePalette();
    });
    return pal;
  }
  function allPages() {
    // Include anything extra the game shows you in its nav (e.g. Forums, staff pages).
    const extra = $$('.side-nav a.link-button').map(a => txt(a.childNodes[1] || a).trim()).filter(n => n && !PAGES[n]);
    return [...Object.keys(PAGES), ...extra];
  }
  function renderPalette(keepSel) {
    const pal = $('#msl-pal'); const q = $('input', pal).value.toLowerCase().trim();
    const score = n => { const s = (n + ' ' + (SHORT[n] || '')).toLowerCase(); if (!q) return 1; if (s.startsWith(q)) return 3; if (s.includes(q)) return 2; let i = 0; for (const ch of s) if (ch === q[i]) i++; return i === q.length ? 1 : 0; };
    palItems = allPages().map(n => [n, score(n)]).filter(([, s]) => s).sort((a, b) => b[1] - a[1]).map(([n]) => n);
    if (!keepSel) palSel = 0;
    const keyOf = Object.fromEntries(Object.entries(HOTKEYS).map(([k, v]) => [v, k]));
    $('ul', pal).innerHTML = palItems.map((n, i) => {
      const b = badgeFor(n);
      return `<li data-page="${n.replace(/"/g, '&quot;')}" class="${i === palSel ? 'sel' : ''}">${n}${SHORT[n] ? ` <span style="color:#7d867d">(${SHORT[n]})</span>` : ''}${b ? `<span class="msl-badge" style="margin-left:6px">${b}</span>` : ''}<small>${keyOf[n] || ''}</small></li>`;
    }).join('');
    $('li.sel', pal)?.scrollIntoView({ block: 'nearest' });
  }
  function openPalette() { const p = $('#msl-pal'); if (!p) return; p.classList.add('open'); const i = $('input', p); i.value = ''; renderPalette(); setTimeout(() => i.focus(), 0); }
  function closePalette() { $('#msl-pal')?.classList.remove('open'); }

  /* ------------------------------------------------------------------ *
   *  Settings menu                                                      *
   * ------------------------------------------------------------------ */
  function openMenu() {
    const pk = currentPage();
    const n = (state.zaps[pk] || []).length;
    const choice = prompt(
      `MeowStreets Lite\n\n` +
      `1  ${state.on ? 'Turn Lite OFF (show original UI)' : 'Turn Lite ON'}   [Alt+Shift+L]\n` +
      `2  ${state.rightCol ? 'Hide' : 'Show'} the game's right-hand column\n` +
      `3  Colours: switch to ${state.torn ? 'the game\'s own green' : 'Torn-style greys'}\n` +
      `4  Zap mode: click things on this page to hide them   [Alt+Z]\n` +
      `5  Un-hide the ${n} thing(s) zapped on "${pk}"\n` +
      `6  Un-hide everything zapped on every page\n\n` +
      `Hotkeys: / or Ctrl+K = go to page · ` + Object.entries(HOTKEYS).map(([k, v]) => `${k}=${SHORT[v] || v}`).join(' ') +
      `\n\nType a number:`, '');
    switch ((choice || '').trim()) {
      case '1': toggleAll(); break;
      case '2': state.rightCol = !state.rightCol; save(); applyFlags(); break;
      case '3': state.torn = !state.torn; save(); applyFlags(); break;
      case '4': toggleZap(); break;
      case '5': delete state.zaps[pk]; save(); applyZaps(); toast('Restored this page'); break;
      case '6': state.zaps = {}; save(); applyZaps(); toast('Restored everything'); break;
    }
  }

  /* ------------------------------------------------------------------ *
   *  Zap mode — click any clutter on a page to hide it there for good   *
   * ------------------------------------------------------------------ */
  function selectorFor(node) {
    const root = $('main') || document.body; const parts = [];
    while (node && node !== root && node.nodeType === 1 && parts.length < 6) {
      let s = node.tagName.toLowerCase();
      const cls = [...node.classList].filter(c => !/^(is-|has-|msl-)|active|open|sel/.test(c)).slice(0, 2);
      if (node.id && !/\d{3,}/.test(node.id)) { parts.unshift(`#${CSS_ESC(node.id)}`); break; }
      if (cls.length) s += '.' + cls.map(CSS_ESC).join('.');
      else { const sib = [...node.parentElement.children].filter(c => c.tagName === node.tagName); if (sib.length > 1) s += `:nth-of-type(${sib.indexOf(node) + 1})`; }
      parts.unshift(s); node = node.parentElement;
    }
    return 'main ' + parts.join(' > ');
  }
  let zapStyle;
  function applyZaps() {
    zapStyle ||= document.head.appendChild(el('style', { id: 'msl-zaps' }));
    const sels = state.on ? (state.zaps[currentPage()] || []) : [];
    zapStyle.textContent = sels.length ? `${sels.join(',\n')} { display: none !important; }` : '';
  }
  let hoverEl;
  function zapHover(e) { if (!state.zapMode) return; hoverEl?.classList.remove('msl-zap-hover'); hoverEl = e.target.closest('main *'); hoverEl?.classList.add('msl-zap-hover'); }
  function zapClick(e) {
    if (!state.zapMode) return;
    const t = e.target.closest('main *'); if (!t) return;
    e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();
    t.classList.remove('msl-zap-hover');
    const pk = currentPage(); const s = selectorFor(t);
    (state.zaps[pk] ||= []).includes(s) || state.zaps[pk].push(s);
    save(); applyZaps(); toast(`Hidden on ${pk}. Alt+Z to stop, ⚙ → 5 to undo`);
  }
  function toggleZap() {
    state.zapMode = !state.zapMode;
    document.documentElement.classList.toggle('msl-zap', state.zapMode);
    hoverEl?.classList.remove('msl-zap-hover');
    toast(state.zapMode ? 'Zap mode ON: click clutter to hide it (Alt+Z to stop)' : 'Zap mode off');
  }

  /* ------------------------------------------------------------------ *
   *  Wiring                                                             *
   * ------------------------------------------------------------------ */
  function applyFlags() {
    const h = document.documentElement.classList;
    h.toggle('msl-on', state.on); h.toggle('msl-dense', state.on);
    h.toggle('msl-right', state.rightCol); h.toggle('msl-tabbar', state.tabbar); h.toggle('msl-torn', state.on && state.torn);
    for (const id of ['msl-hud', 'msl-nav']) { const n = document.getElementById(id); if (n) n.style.display = state.on ? '' : 'none'; }
    applyZaps();
  }
  function toggleAll() { if (state.zapMode) toggleZap(); state.on = !state.on; save(); applyFlags(); toast(state.on ? 'Lite on' : 'Original UI (Alt+Shift+L to switch back)'); }

  function mount() {
    if ($('#msl-hud') || !$('.app .sidebar')) return false; // only once the signed-in game shell exists
    document.body.append(buildHud(), buildNav(), buildPalette(), el('div', { id: 'msl-toast' }));
    applyFlags(); updateHud(); updateNav();
    return true;
  }

  // Styles go in immediately so the original UI never flashes.
  (typeof GM_addStyle === 'function' ? GM_addStyle : c => document.documentElement.appendChild(el('style', { textContent: c })))(CSS);
  if (state.on) document.documentElement.classList.add('msl-on', 'msl-dense', ...(state.torn ? ['msl-torn'] : []));

  document.addEventListener('keydown', e => {
    if (e.altKey && e.shiftKey && e.code === 'KeyL') { e.preventDefault(); return toggleAll(); }
    if (e.altKey && e.code === 'KeyZ') { e.preventDefault(); return toggleZap(); }
    if (!state.on || typing(e) || !$('#msl-hud')) return;
    if ((e.key === 'k' && (e.ctrlKey || e.metaKey)) || (e.key === '/' && !e.ctrlKey && !e.metaKey)) { e.preventDefault(); return openPalette(); }
    if (e.key === 'Escape') { closePalette(); if (state.zapMode) toggleZap(); return; }
    if (e.ctrlKey || e.metaKey || e.altKey || $('#msl-pal.open')) return;
    const page = HOTKEYS[e.key.toLowerCase()];
    if (page) { e.preventDefault(); go(page); }
  }, true);
  document.addEventListener('click', e => {
    if (!state.on || state.zapMode) return;
    const top = e.target.closest('.chat-panel .ch-top');
    if (top && !e.target.closest('button')) top.querySelector('.ch-fold')?.click();
  });
  document.addEventListener('mouseover', zapHover, true);
  document.addEventListener('click', zapClick, true);

  // The game re-renders constantly over its websocket; refresh our mirror cheaply.
  // Ignore changes we make ourselves, or every HUD repaint would trigger another one (a busy loop).
  const ours = n => { const e = n && (n.nodeType === 1 ? n : n.parentElement); return !!e?.closest?.('#msl-hud,#msl-nav,#msl-pet,#msl-pal,#msl-toast,#msl-jobs'); };
  let queued = false;
  const tick = () => { queued = false; if (!$('#msl-hud') && !mount()) return; updateHud(); updateNav(); updatePet(); updateJobs(); };
  const schedule = () => { if (!queued) { queued = true; requestAnimationFrame(tick); } };
  const start = () => {
    new MutationObserver(muts => { if (muts.some(m => !ours(m.target))) schedule(); }).observe(document.body, { subtree: true, childList: true, characterData: true, attributes: true, attributeFilter: ['class', 'aria-valuenow', 'aria-label'] });
    let last = location.pathname;
    setInterval(() => { if (location.pathname !== last) { last = location.pathname; applyZaps(); } schedule(); }, 1000);
    schedule();
  };
  document.body ? start() : document.addEventListener('DOMContentLoaded', start);
})();
