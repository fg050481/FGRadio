'use strict';
/* FGRadio web — same look & feel as the Android app, same radio-browser catalogue.
   Playback is a plain <audio>; favourites / URLs / settings live in localStorage.      */

const API = 'https://de1.api.radio-browser.info';

// Palette — mirrors the Android "Clásico" ... "Mono" themes.
const THEMES = [
  ['Classic', '#14161C','#232733','#3A4052','#031007','#3DFF5E','#1F9A38','#D9DEEE','#8D96B0','#343A4E'],
  ['Neon',    '#0B0820','#1B1340','#4A2FA0','#05031A','#34E3FF','#1A7F95','#E6E9FF','#9A93D0','#33237A'],
  ['Amber',   '#1A1209','#2F2312','#5A4524','#120A02','#FFB02E','#9A6510','#F3E6C4','#A08A63','#4B3A1D'],
  ['Ruby',    '#1A0A0C','#331216','#7A2A32','#140203','#FF4D4D','#A01F1F','#F3DADA','#B08A8E','#5A2029'],
  ['Synthwave','#12002B','#1E0A45','#FF2BD6','#0A001A','#00F0FF','#FF2BD6','#F0E6FF','#B98CFF','#3A1380'],
  ['Forest',  '#0E1A10','#1D3321','#3F6B3A','#030D05','#B6FF4A','#5A9A1A','#E0F0DC','#8AAB88','#2F5133'],
  ['Mono',    '#0A0A0A','#1C1C1C','#555555','#000000','#FFFFFF','#888888','#EEEEEE','#999999','#333333'],
];
const VAR_KEYS = ['bg','panel','edge','lcd','led','led2','txt','mut','btn'];

// Country chips: [code, flag+name]. A code like "AR:Mendoza" means country AR, state Mendoza.
const QUICK = [
  ['US','🇺🇸 USA'], ['AR','🇦🇷 Argentina'], ['UA','🇺🇦 Ukraine'], ['MX','🇲🇽 Mexico'],
  ['ES','🇪🇸 Spain'], ['CA','🇨🇦 Canada'], ['AU','🇦🇺 Australia'],
  ['AR:Mendoza','🍇 Mendoza'], ['CA:Ontario','🍁 Ontario'], ['KR','🇰🇷 South Korea'], ['','🌍 All'],
];
const ccOf = k => k.split(':')[0];
const stateOf = k => k.includes(':') ? k.split(':')[1] : '';

// Genres: [id, label, radio-browser tag list]
const GENRES = [
  ['rock','🎸 Rock','rock'], ['pop','🎤 Pop','pop'], ['hiphop','🎧 Hip-hop','hip hop,rap'],
  ['electronic','💿 Electronic','electronic,dance,house'], ['latin','💃 Latin','latin,cumbia,salsa'],
  ['jazz','🎷 Jazz','jazz'], ['classical','🎻 Classical','classical'], ['reggae','🌴 Reggae','reggae'],
  ['country','🤠 Country','country'], ['metal','🤘 Metal','metal'], ['oldies','📻 Oldies','oldies,80s,90s'],
  ['chill','🌙 Chill','chillout,ambient,lounge'], ['news','📰 News','news,talk'], ['christian','🙏 Religious','christian'],
];

// ---- state ----
const S = {
  tab:'radio', cc: localStorage.getItem('fg_cc') ?? 'US', genre:'', q:'',
  radio:[], favs:[], urls:[], files:[],
  playingList:null, playingTab:'radio', nowId:null, lastRandom:null,
  cache:{},            // "cc|genre|q" -> stations ; also feeds per-country counts
  countryCount:{},     // code -> number known so far
};
const $ = s => document.querySelector(s);
const audio = $('#audio');

// ---- storage ----
const load = (k,d)=>{ try{ return JSON.parse(localStorage.getItem(k)) ?? d; }catch{ return d; } };
const save = (k,v)=> localStorage.setItem(k, JSON.stringify(v));
S.favs = load('fg_favs', []);
S.urls = load('fg_urls', []);

// ---- theme ----
function applyTheme(i){
  const t = THEMES[((i%THEMES.length)+THEMES.length)%THEMES.length];
  VAR_KEYS.forEach((k,n)=> document.documentElement.style.setProperty('--'+k, t[n+1]));
  document.querySelector('meta[name=theme-color]').setAttribute('content', t[1]);
  save('fg_theme', i);
}
applyTheme(load('fg_theme', 0));
$('#paletteBtn').onclick = ()=> applyTheme(load('fg_theme',0)+1);

// ---- clock ----
setInterval(()=>{ $('#clock').textContent = new Date().toLocaleTimeString(); }, 1000);
$('#clock').textContent = new Date().toLocaleTimeString();

// ---- radio-browser ----
async function fetchStations(cc, genreId, q){
  const p = new URLSearchParams({hidebroken:'true', order:'clickcount', reverse:'true', limit:'300'});
  if(ccOf(cc)) p.set('countrycode', ccOf(cc));
  if(stateOf(cc)) p.set('state', stateOf(cc));
  const g = GENRES.find(x=>x[0]===genreId);
  if(g) p.set('tagList', g[2]);
  if(q) p.set('name', q);
  const res = await fetch(`${API}/json/stations/search?${p}`);
  if(!res.ok) throw new Error('HTTP '+res.status);
  const arr = await res.json();
  const seen = new Set(); const out = [];
  for(const o of arr){
    const url = o.url_resolved || o.url; if(!url) continue;
    const key = url.replace(/^https?:\/\//,'').replace(/\/+$/,'');
    if(seen.has(key)) continue; seen.add(key);
    out.push({
      id:o.stationuuid, title:o.name?.trim()||'(no name)', url,
      country:o.country||'', cc:(o.countrycode||'').toUpperCase(), state:o.state||'',
      bitrate:o.bitrate||0, tags:o.tags||'', logo:o.favicon||'',
      pop:(o.clickcount||0)+(o.votes||0),
    });
  }
  out.sort((a,b)=> b.pop - a.pop);
  return out;
}

async function loadRadio(force){
  const key = `${S.cc}|${S.genre}|${S.q}`;
  if(!force && S.cache[key]){ S.radio = S.cache[key]; render(); return; }
  setMsg('Loading…');
  try{
    const list = await fetchStations(S.cc, S.genre, S.q);
    S.cache[key] = list; S.radio = list;
    S.countryCount[S.cc] = list.length;        // feeds the number under the chip
    renderCountryChips();
    render();
    if(!list.length) setMsg('No stations found. Try another country or clear the search.');
  }catch(e){
    setMsg('Could not reach the station directory ('+e.message+'). Tap ↻ to retry.');
  }
}

// ---- current list shown in the pane ----
function shown(){
  if(S.tab==='fav') return S.favs;
  if(S.tab==='mp3') return S.files;
  if(S.tab==='urls') return S.urls;
  return S.radio;
}

// ---- playback ----
function play(list, i){
  if(i<0 || i>=list.length) return;
  S.playingList = list; S.playingTab = S.tab;
  const st = list[i];
  S.nowId = st.id;
  let url = st.url;
  // On an https page the browser blocks http streams; try the https form first.
  if(location.protocol==='https:' && url.startsWith('http://')) url = 'https://'+url.slice(7);
  audio.src = url;
  audio.play().catch(()=>{ /* user-gesture / network issues surface via 'error' */ });
  setNow(st, 'Connecting…', true);
  render();
}
function current(){
  const l = S.playingList; if(!l) return -1;
  return l.findIndex(x=>x.id===S.nowId);
}
function step(dir){
  const l = S.playingList; if(!l||!l.length) return;
  let i = current(); if(i<0) i = 0;
  else i = (i + dir + l.length) % l.length;
  play(l, i);
}
function playRandom(){
  if(S.tab!=='radio') selectTab('radio');
  let pool = S.radio;
  if(!pool.length){ loadRadio(false).then(()=>{ if(S.radio.length) playRandom(); }); return; }
  let choices = pool.length>1 ? pool.filter(s=>s.id!==S.lastRandom) : pool;
  const st = choices[Math.floor(Math.random()*choices.length)];
  S.lastRandom = st.id;
  play(pool, pool.findIndex(s=>s.id===st.id));
}

audio.addEventListener('playing', ()=>{ const st=nowStation(); if(st) setNow(st, isLocal(st)?'PLAYING':'LIVE', true); vizOn=true; });
audio.addEventListener('pause',   ()=>{ vizOn=false; const st=nowStation(); if(st) setNow(st, 'Paused', false); });
audio.addEventListener('waiting', ()=>{ const st=nowStation(); if(st) setNow(st, 'Loading…', true); });
audio.addEventListener('error',   ()=>{
  const st=nowStation(); if(!st) return;
  const http = st.url.startsWith('http://');
  setNow(st, http && location.protocol==='https:' ? 'Blocked (http-only stream)' : 'Stream error', false);
  vizOn=false;
});
function nowStation(){ const l=S.playingList; return l? l.find(x=>x.id===S.nowId) : null; }
function isLocal(st){ return !!st && st.local; }

// transport buttons
document.querySelectorAll('.tb').forEach(b=> b.onclick = ()=>{
  const k=b.dataset.k;
  if(k==='play'){
    if(audio.getAttribute('src')) audio.play().catch(()=>{});
    else { // resumed after Stop: replay the last station
      const l=S.playingList, i = l ? l.findIndex(x=>x.id===S.nowId) : -1;
      if(i>=0) play(l, i);
    }
  }
  else if(k==='pause') audio.pause();
  else if(k==='stop'){ audio.pause(); audio.removeAttribute('src'); audio.load(); vizOn=false;
    const st=nowStation(); if(st) setNow(st,'Stopped',false); render(); } // keep nowId so Play / pin still work
  else if(k==='next') step(1);
  else if(k==='prev') step(-1);
});

// volume
const vol = $('#vol');
vol.value = load('fg_vol', 80);
audio.volume = vol.value/100; $('#volLabel').textContent = vol.value+'%';
vol.oninput = ()=>{ audio.volume = vol.value/100; $('#volLabel').textContent = vol.value+'%'; save('fg_vol', +vol.value); };

// pin: find what's playing, switching country/clearing filters if needed
$('#pinBtn').onclick = ()=>{
  const st = nowStation();
  if(!st){ toast('Nothing is playing'); return; }
  if(S.playingTab!==S.tab) selectTab(S.playingTab);
  if(S.tab==='radio' && !S.radio.some(x=>x.id===st.id)){
    const key = QUICK.map(x=>x[0]).find(k=>k && ccOf(k)===st.cc) ?? '';
    S.cc = key; save('fg_cc', key); S.genre=''; S.q=''; $('#search').value='';
    renderCountryChips(); renderGenreChips();
    loadRadio(false).then(scrollToPlaying);
    return;
  }
  scrollToPlaying();
};
function scrollToPlaying(){
  const el = document.querySelector('.row.playing');
  if(el) el.scrollIntoView({behavior:'smooth', block:'center'});
  else toast("This station isn't in this list");
}

// ---- now-playing header ----
function setNow(st, state, live){
  $('#nowTitle').textContent = st ? st.title : 'FGRADIO';
  $('#stateTxt').textContent = st ? state : 'search a station or open your MP3s';
  const on = !!st && live;
  $('#stateDot').classList.toggle('off', !on);
  $('#liveTxt').textContent = st && isLocal(st) ? 'PLAY' : 'LIVE';
  $('#liveTxt').classList.toggle('off', !on);
  $('#liveWrap').querySelector('.live-ico').classList.toggle('off', !on);
  const logo = $('#nowLogo');
  if(st && st.logo){ logo.src = st.logo; logo.style.display='block'; logo.onerror=()=>logo.style.display='none'; }
  else logo.style.display='none';
}
function setNowState(){ const st=nowStation(); setNow(st, st?($('#stateTxt').textContent):'', !$('#stateDot').classList.contains('off')); }

// ---- tabs ----
function selectTab(t){
  S.tab = t;
  document.querySelectorAll('.tab').forEach(b=> b.classList.toggle('on', b.dataset.tab===t));
  $('#searchRow').hidden = t!=='radio';
  $('#countryChips').hidden = t!=='radio';
  $('#genreChips').hidden = t!=='radio';
  $('#urlForm').hidden = t!=='urls';
  $('#mp3Bar').hidden = t!=='mp3';
  if(t==='radio' && !S.radio.length) loadRadio(false); else render();
}
document.querySelectorAll('.tab').forEach(b=> b.onclick = ()=> selectTab(b.dataset.tab));

// ---- chips ----
function renderCountryChips(){
  const box = $('#countryChips'); box.innerHTML='';
  for(const [code,name] of QUICK){
    const n = S.countryCount[code];
    const c = document.createElement('div');
    c.className = 'chip'+(code===S.cc?' on':'');
    c.innerHTML = `<div class="cname">${name}</div><div class="ccount">${n==null?'·':n}</div>`;
    c.onclick = ()=>{ S.cc=code; save('fg_cc',code); S.q=''; $('#search').value=''; renderCountryChips(); loadRadio(false); };
    box.appendChild(c);
  }
}
function renderGenreChips(){
  const box = $('#genreChips'); box.innerHTML='';
  const mk = (id,label)=>{
    const c=document.createElement('div'); c.className='chip'+(id===S.genre?' on':'');
    c.innerHTML=`<div class="cname">${label}</div>`;
    c.onclick=()=>{ S.genre = (S.genre===id?'':id); renderGenreChips(); loadRadio(false); };
    box.appendChild(c);
  };
  mk('','🎵 All');
  for(const [id,label] of GENRES) mk(id,label);
}

// ---- list ----
function isFav(id){ return S.favs.some(f=>f.id===id); }
function toggleFav(st){
  if(isFav(st.id)) S.favs = S.favs.filter(f=>f.id!==st.id);
  else S.favs = [...S.favs, st];
  save('fg_favs', S.favs); render();
}
function render(){
  renderCountryChips();
  const list = shown();
  const ul = $('#list'); ul.innerHTML='';
  const empty = {
    radio:'Pick a country or search a station.',
    fav:'No favourites yet. Tap ☆ on a station to save it.',
    mp3:'Tap ＋ ADD MUSIC to play files from this device.',
    urls:'Paste any stream URL and save it.',
  }[S.tab];
  if(!list.length){ setMsg(empty); return; }
  setMsg(null);
  list.forEach((st,i)=>{
    const li = document.createElement('li');
    li.className = 'row'+(st.id===S.nowId?' playing':'');
    const sub = st.local ? 'Local file'
      : [st.country, st.bitrate?st.bitrate+'k':'', (st.tags||'').split(',').slice(0,2).join(', ')].filter(Boolean).join(' · ');
    li.innerHTML = `
      <div class="ico">${st.logo?`<img src="${st.logo}" style="width:100%;height:100%;border-radius:9px;object-fit:cover" onerror="this.replaceWith(document.createTextNode('📻'))">`:'📻'}</div>
      <div class="meta"><div class="rtitle">${esc(st.title)}</div><div class="rsub">${esc(sub)}</div></div>
      ${st.local?'':`<div class="star${isFav(st.id)?' on':''}">${isFav(st.id)?'★':'☆'}</div>`}`;
    li.querySelector('.meta').onclick = ()=> play(list, i);
    li.querySelector('.ico').onclick = ()=> play(list, i);
    const star = li.querySelector('.star');
    if(star) star.onclick = (e)=>{ e.stopPropagation(); toggleFav(st); };
    ul.appendChild(li);
  });
}
function setMsg(t){ const m=$('#msg'); if(t){ m.hidden=false; m.textContent=t; } else m.hidden=true; }
const esc = s => (s||'').replace(/[&<>"]/g, c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));

// ---- search row ----
let searchTimer;
$('#search').addEventListener('input', e=>{
  clearTimeout(searchTimer);
  searchTimer = setTimeout(()=>{ S.q = e.target.value.trim(); loadRadio(false); }, 350);
});
$('#searchBtn').onclick = ()=>{ S.q = $('#search').value.trim(); loadRadio(true); };
$('#clearBtn').onclick = ()=>{ $('#search').value=''; S.q=''; S.genre=''; renderGenreChips(); loadRadio(false); };
$('#randomBtn').onclick = playRandom;
$('#refreshBtn').onclick = ()=> loadRadio(true);

// ---- URLs tab ----
function addUrl(test){
  const url = $('#uurl').value.trim(); if(!url) return;
  const name = $('#uname').value.trim() || url;
  const st = {id:'u_'+Date.now(), title:name, url, local:false, tags:'', country:'', bitrate:0, logo:''};
  S.urls = [st, ...S.urls]; save('fg_urls', S.urls);
  $('#uname').value=''; $('#uurl').value='';
  render();
  if(test) play(S.urls, 0);
}
$('#uSave').onclick = ()=> addUrl(false);
$('#uTest').onclick = ()=> addUrl(true);

// ---- MP3 tab ----
$('#addFiles').onclick = ()=> $('#filePicker').click();
$('#filePicker').onchange = (e)=>{
  for(const f of e.target.files){
    S.files.push({ id:'f_'+Date.now()+'_'+Math.random().toString(36).slice(2,7),
      title:f.name.replace(/\.[^.]+$/,''), url:URL.createObjectURL(f), local:true });
  }
  render();
};

// ---- visualizer (decorative; a true spectrum needs CORS the streams don't grant) ----
const cv = $('#viz'), cx = cv.getContext('2d');
let vizOn=false, bars=28, lev=[], tgt=[];
for(let i=0;i<bars;i++){ lev[i]=0; tgt[i]=0; }
function resizeViz(){ const r=cv.getBoundingClientRect(); cv.width=r.width*devicePixelRatio; cv.height=r.height*devicePixelRatio; }
addEventListener('resize', resizeViz);
function drawViz(){
  requestAnimationFrame(drawViz);
  if(!cv.width) resizeViz();
  const w=cv.width, h=cv.height; cx.clearRect(0,0,w,h);
  const led = getComputedStyle(document.documentElement).getPropertyValue('--led').trim();
  const bw = w/bars;
  for(let i=0;i<bars;i++){
    if(vizOn){ if(Math.random()<0.2) tgt[i]=Math.random(); }
    else tgt[i]=0.03;
    lev[i] += (tgt[i]-lev[i])*0.25;
    const bh = Math.max(2, lev[i]*h);
    const g = cx.createLinearGradient(0,h,0,h-bh);
    g.addColorStop(0, led); g.addColorStop(1, '#ff8a2b');
    cx.fillStyle = g;
    cx.fillRect(i*bw+1, h-bh, bw-2, bh);
  }
}
drawViz();

// ---- toast ----
let toastEl;
function toast(t){
  if(!toastEl){ toastEl=document.createElement('div'); toastEl.style.cssText=
    'position:fixed;left:50%;bottom:40px;transform:translateX(-50%);background:#000c;color:#fff;padding:10px 16px;border-radius:20px;font-size:13px;z-index:9;transition:opacity .3s';
    document.body.appendChild(toastEl); }
  toastEl.textContent=t; toastEl.style.opacity='1';
  clearTimeout(toast._t); toast._t=setTimeout(()=> toastEl.style.opacity='0', 1800);
}

// ---- boot ----
$('#footText').textContent = 'FGRadio web · stations from radio-browser.info · http-only streams are blocked by the browser on this page';
renderCountryChips(); renderGenreChips(); resizeViz();
selectTab('radio');
