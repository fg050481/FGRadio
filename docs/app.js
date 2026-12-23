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

// Country chips: [code, flag+name]. "AR:Mendoza" means country AR, state Mendoza.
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

// ---- i18n (ES/EN, like the Android app) ----
const T = {
  en:{ searchph:'Search station, genre or city…', search:'SEARCH', save:'+ SAVE', test:'▶ TEST',
    addmusic:'＋ ADD MUSIC', uname:'Station name (optional)',
    playing:'PLAYING', live:'LIVE', paused:'Paused', stopped:'Stopped', connecting:'Connecting…', loading:'Loading…',
    blocked:'Blocked (http-only stream)', streamerr:'Stream error',
    nowdefault:'search a station or open your MP3s',
    loadingdir:'Loading…', dirfail:'Could not reach the station directory',
    nofound:'No stations found. Try another country or clear the search.',
    nothingplaying:'Nothing is playing', notinlist:"This station isn't in this list",
    nostations:'No stations here yet — tap ↻ to discover some first.',
    emptyradio:'Pick a country or search a station.', emptyfav:'No favourites yet. Tap ☆ on a station to save it.',
    emptymp3:'Tap ＋ ADD MUSIC to play files from this device.', emptyurls:'Paste any stream URL and save it.',
    foot:'FGRadio web · stations from radio-browser.info · http-only streams are blocked by the browser on this page',
    allg:'🎵 All', countries:'Countries', genres:'Genres', local:'Local file',
    moren:'more stations', nomore:'No more stations for this filter.' },
  es:{ searchph:'Buscar estación, género o ciudad…', search:'BUSCAR', save:'+ GUARDAR', test:'▶ PROBAR',
    addmusic:'＋ AGREGAR', uname:'Nombre de la estación (opcional)',
    playing:'REPRODUCIENDO', live:'EN VIVO', paused:'Pausado', stopped:'Detenido', connecting:'Conectando…', loading:'Cargando…',
    blocked:'Bloqueado (stream http)', streamerr:'Error de stream',
    nowdefault:'busca una estación o abre tus MP3',
    loadingdir:'Cargando…', dirfail:'No se pudo conectar al directorio de estaciones',
    nofound:'No se encontraron estaciones. Prueba otro país o limpia la búsqueda.',
    nothingplaying:'No se está reproduciendo nada', notinlist:'Esta estación no está en esta lista',
    nostations:'Aún no hay estaciones aquí — toca ↻ para descubrir algunas.',
    emptyradio:'Elige un país o busca una estación.', emptyfav:'Aún no tienes favoritas. Toca ☆ en una estación.',
    emptymp3:'Toca ＋ AGREGAR para reproducir archivos del dispositivo.', emptyurls:'Pega la URL de cualquier stream y guárdala.',
    foot:'FGRadio web · estaciones de radio-browser.info · el navegador bloquea los streams http en esta página',
    allg:'🎵 Todos', countries:'Países', genres:'Géneros', local:'Archivo local',
    moren:'estaciones más', nomore:'No hay más estaciones para este filtro.' },
};
let lang = localStorage.getItem('fg_lang') || (navigator.language||'en').slice(0,2);
if(!T[lang]) lang = 'en';
const t = k => (T[lang][k] ?? T.en[k] ?? k);

// ---- state ----
const S = {
  tab:'radio', cc: localStorage.getItem('fg_cc') ?? 'US', genre:'', q:'',
  radio:[], favs:[], urls:[], files:[],
  playingList:null, playingTab:'radio', nowId:null, nowState:'live', lastRandom:null,
  cache:{}, countryCount:{}, page:0,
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
  const th = THEMES[((i%THEMES.length)+THEMES.length)%THEMES.length];
  VAR_KEYS.forEach((k,n)=> document.documentElement.style.setProperty('--'+k, th[n+1]));
  document.querySelector('meta[name=theme-color]').setAttribute('content', th[1]);
  save('fg_theme', i);
}
applyTheme(load('fg_theme', 0));
$('#paletteBtn').onclick = ()=> applyTheme(load('fg_theme',0)+1);

// ---- language ----
function applyLang(){
  $('#langBtn').textContent = lang.toUpperCase();
  $('#search').placeholder = t('searchph');
  $('#searchBtn').textContent = t('search');
  $('#uSave').textContent = t('save'); $('#uTest').textContent = t('test');
  $('#uname').placeholder = t('uname'); $('#addFiles').textContent = t('addmusic');
  $('#footText').textContent = t('foot');
  renderGenreChips(); render(); setNowState();
}
$('#langBtn').onclick = ()=>{ lang = lang==='en'?'es':'en'; localStorage.setItem('fg_lang', lang); applyLang(); };

// ---- clock ----
setInterval(()=>{ $('#clock').textContent = new Date().toLocaleTimeString(); }, 1000);
$('#clock').textContent = new Date().toLocaleTimeString();

// keep only real https logos — drops "", "null", http (mixed-content) so they never
// become failing image requests that flood the console.
function httpsLogo(u){ return (typeof u==='string' && /^https:\/\/\S+/i.test(u) && u!=='null') ? u : ''; }

// ---- radio-browser ----
const PAGE = 300;
async function fetchStations(cc, genreId, q, offset){
  const p = new URLSearchParams({hidebroken:'true', order:'clickcount', reverse:'true', limit:String(PAGE)});
  if(offset) p.set('offset', String(offset));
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
      bitrate:o.bitrate||0, tags:o.tags||'', logo:httpsLogo(o.favicon),
      pop:(o.clickcount||0)+(o.votes||0),
    });
  }
  out.sort((a,b)=> b.pop - a.pop);
  return out;
}

let loadingMore = false;
async function loadRadio(force, more){
  const key = `${S.cc}|${S.genre}|${S.q}`;
  if(!more && !force && S.cache[key]){ S.radio = S.cache[key]; S.page = Math.ceil(S.radio.length/PAGE); render(); return; }
  if(more){
    if(loadingMore) return;
    loadingMore = true; setMsg(null); toast(t('loadingdir'));
  } else {
    S.page = 0; setMsg(t('loadingdir'));
  }
  try{
    const offset = more ? S.page * PAGE : 0;
    const batch = await fetchStations(S.cc, S.genre, S.q, offset);
    let list;
    if(more){
      const seen = new Set(S.radio.map(s=>s.id));
      const add = batch.filter(s=>!seen.has(s.id));
      list = [...S.radio, ...add];
      S.page += 1;
      toast(add.length ? `+${add.length} ${t('moren')}` : t('nomore'));
    } else {
      list = batch; S.page = 1;
    }
    S.cache[key] = list; S.radio = list;
    S.countryCount[S.cc] = list.length;
    renderCountryChips(); render();
    if(!list.length) setMsg(t('nofound'));
  }catch(e){
    if(more) toast(t('dirfail')); else setMsg(t('dirfail')+' ('+e.message+').');
  }finally{ loadingMore = false; }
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
  const st = list[i]; S.nowId = st.id;
  let url = st.url;
  if(location.protocol==='https:' && url.startsWith('http://')) url = 'https://'+url.slice(7);
  vizOn = false;              // freeze bars until the stream actually plays
  audio.src = url;
  audio.play().catch(()=>{});
  setNow(st, 'connecting');
  render();
}
function current(){ const l=S.playingList; return l? l.findIndex(x=>x.id===S.nowId) : -1; }
function step(dir){
  const l=S.playingList; if(!l||!l.length) return;
  let i=current(); i = i<0 ? 0 : (i+dir+l.length)%l.length;
  play(l, i);
}
function playRandom(){
  if(S.tab!=='radio') selectTab('radio');
  const pool = S.radio;
  if(!pool.length){ loadRadio(false).then(()=>{ if(S.radio.length) playRandom(); }); return; }
  const choices = pool.length>1 ? pool.filter(s=>s.id!==S.lastRandom) : pool;
  const st = choices[Math.floor(Math.random()*choices.length)];
  S.lastRandom = st.id;
  play(pool, pool.findIndex(s=>s.id===st.id));
}
function nowStation(){ const l=S.playingList; return l? l.find(x=>x.id===S.nowId) : null; }
function isLocal(st){ return !!st && st.local; }

// vizOn is true only while audio is really coming through — not while buffering/loading.
audio.addEventListener('playing', ()=>{ vizOn=true; const st=nowStation(); if(st) setNow(st, isLocal(st)?'playing':'live'); });
audio.addEventListener('pause',   ()=>{ vizOn=false; const st=nowStation(); if(st && audio.getAttribute('src')) setNow(st,'paused'); });
audio.addEventListener('waiting', ()=>{ vizOn=false; const st=nowStation(); if(st) setNow(st,'loading'); });
audio.addEventListener('stalled', ()=>{ vizOn=false; });
audio.addEventListener('ended',   ()=>{ vizOn=false; });
audio.addEventListener('error',   ()=>{ vizOn=false; const st=nowStation(); if(!st) return;
  const http = st.url.startsWith('http://');
  setNow(st, (http && location.protocol==='https:') ? 'blocked' : 'streamerr'); });

// transport
document.querySelectorAll('.tb').forEach(b=> b.onclick = ()=>{
  const k=b.dataset.k;
  if(k==='play'){
    if(audio.getAttribute('src')) audio.play().catch(()=>{});
    else { const l=S.playingList, i=l?l.findIndex(x=>x.id===S.nowId):-1; if(i>=0) play(l,i); }
  }
  else if(k==='pause') audio.pause();
  else if(k==='stop'){ audio.pause(); audio.removeAttribute('src'); audio.load(); vizOn=false;
    const st=nowStation(); if(st) setNow(st,'stopped'); render(); }
  else if(k==='next') step(1);
  else if(k==='prev') step(-1);
});

// volume
const vol = $('#vol');
vol.value = load('fg_vol', 80);
audio.volume = vol.value/100; $('#volLabel').textContent = vol.value+'%';
vol.oninput = ()=>{ audio.volume = vol.value/100; $('#volLabel').textContent = vol.value+'%'; save('fg_vol', +vol.value); };

// pin
$('#pinBtn').onclick = ()=>{
  const st = nowStation();
  if(!st){ toast(t('nothingplaying')); return; }
  if(S.playingTab!==S.tab) selectTab(S.playingTab);
  if(S.tab==='radio' && !S.radio.some(x=>x.id===st.id)){
    const key = QUICK.map(x=>x[0]).find(k=>k && ccOf(k)===st.cc) ?? '';
    S.cc=key; save('fg_cc',key); S.genre=''; S.q=''; $('#search').value='';
    renderCountryChips(); renderGenreChips();
    loadRadio(false).then(scrollToPlaying);
    return;
  }
  scrollToPlaying();
};
function scrollToPlaying(){
  const el = document.querySelector('.row.playing');
  if(el) el.scrollIntoView({behavior:'smooth', block:'center'});
  else toast(t('notinlist'));
}

// which transport button stays pushed-in for a given state
function litKey(stateKey){
  if(['playing','live','loading','connecting'].includes(stateKey)) return 'play';
  if(stateKey==='paused') return 'pause';
  if(stateKey==='stopped') return 'stop';
  return null;
}
function setTransport(stateKey){
  const lit = litKey(stateKey);
  document.querySelectorAll('.tb').forEach(b=> b.classList.toggle('lit', b.dataset.k===lit));
}

// ---- now-playing header (with n/total position, like the app) ----
function setNow(st, stateKey){
  S.nowState = stateKey;
  setTransport(st ? stateKey : null);
  const title = $('#nowTitle'), txt=$('#stateTxt'), dot=$('#stateDot'),
        lico=$('#liveWrap').querySelector('.live-ico'), ltxt=$('#liveTxt'), logo=$('#nowLogo');
  if(!st){
    title.textContent='FGRADIO'; txt.textContent=t('nowdefault');
    dot.classList.add('off'); lico.classList.add('off'); ltxt.classList.add('off');
    logo.style.display='none'; return;
  }
  const l=S.playingList, i=l?l.findIndex(x=>x.id===st.id):-1;
  const pos = (l&&i>=0)? ` · ${i+1}/${l.length}` : '';
  title.textContent = st.title;
  txt.textContent = t(stateKey) + pos;
  const playingLike = ['playing','live','loading','connecting'].includes(stateKey);
  dot.classList.toggle('off', !playingLike);
  lico.classList.toggle('off', !playingLike);
  ltxt.classList.toggle('off', !playingLike);
  ltxt.textContent = isLocal(st) ? t('playing').slice(0,4) : t('live');
  if(st.logo){ logo.src=st.logo; logo.style.display='block'; logo.onerror=()=>logo.style.display='none'; }
  else logo.style.display='none';
}
function setNowState(){ const st=nowStation(); setNow(st, st? S.nowState : null); }

// ---- tabs ----
function selectTab(tab){
  S.tab = tab;
  document.querySelectorAll('.tab').forEach(b=> b.classList.toggle('on', b.dataset.tab===tab));
  $('#searchRow').hidden = tab!=='radio';
  $('#countryChips').hidden = tab!=='radio';
  $('#genreChips').hidden = tab!=='radio';
  $('#urlForm').hidden = tab!=='urls';
  $('#mp3Bar').hidden = tab!=='mp3';
  $('#discover').hidden = tab!=='discover';
  $('#list').hidden = tab==='discover';
  if(tab==='discover'){ $('#msg').hidden=true; renderDiscover(); return; }
  if(tab==='radio' && !S.radio.length) loadRadio(false); else render();
}
document.querySelectorAll('.tab').forEach(b=> b.onclick = ()=> selectTab(b.dataset.tab));

// ---- chips ----
function renderCountryChips(){
  const box=$('#countryChips'); box.innerHTML='';
  for(const [code,name] of QUICK){
    const n=S.countryCount[code];
    const c=document.createElement('div');
    c.className='chip'+(code===S.cc?' on':'');
    c.innerHTML=`<div class="cname">${name}</div><div class="ccount">${n==null?'·':n}</div>`;
    c.onclick=()=>{ S.cc=code; save('fg_cc',code); S.q=''; $('#search').value=''; renderCountryChips(); loadRadio(false); };
    box.appendChild(c);
  }
}
function renderGenreChips(){
  const box=$('#genreChips'); box.innerHTML='';
  const mk=(id,label)=>{ const c=document.createElement('div'); c.className='chip'+(id===S.genre?' on':'');
    c.innerHTML=`<div class="cname">${label}</div>`;
    c.onclick=()=>{ S.genre=(S.genre===id?'':id); renderGenreChips(); loadRadio(false); }; box.appendChild(c); };
  mk('', t('allg'));
  for(const [id,label] of GENRES) mk(id,label);
}

// ---- discover tab ----
function renderDiscover(){
  const box=$('#discover'); box.innerHTML='';
  const section=(title, cells)=>{
    const h=document.createElement('div'); h.className='disco-h'; h.textContent=title; box.appendChild(h);
    const g=document.createElement('div'); g.className='disco-grid';
    for(const c of cells) g.appendChild(c); box.appendChild(g);
  };
  const cell=(label,count,onclick)=>{ const d=document.createElement('div'); d.className='disco-cell';
    d.innerHTML=`<span class="dc-name">${label}</span>${count!=null?`<span class="dc-count">${count}</span>`:''}`;
    d.onclick=onclick; return d; };
  section(t('countries'), QUICK.filter(x=>x[0]).map(([code,name])=>
    cell(name, S.countryCount[code]??null, ()=>{ S.cc=code; save('fg_cc',code); S.genre=''; S.q=''; $('#search').value='';
      renderCountryChips(); renderGenreChips(); selectTab('radio'); loadRadio(false); })));
  section(t('genres'), GENRES.map(([id,label])=>
    cell(label, null, ()=>{ S.genre=id; renderGenreChips(); selectTab('radio'); loadRadio(false); })));
}

// ---- list ----
function isFav(id){ return S.favs.some(f=>f.id===id); }
function toggleFav(st){
  S.favs = isFav(st.id) ? S.favs.filter(f=>f.id!==st.id) : [...S.favs, st];
  save('fg_favs', S.favs); render();
}
function render(){
  if(S.tab==='discover') return;
  renderCountryChips();
  const list = shown();
  const ul=$('#list'); ul.innerHTML='';
  const empty = { radio:t('emptyradio'), fav:t('emptyfav'), mp3:t('emptymp3'), urls:t('emptyurls') }[S.tab];
  if(!list.length){ setMsg(empty); return; }
  setMsg(null);
  list.forEach((st,i)=>{
    const li=document.createElement('li');
    li.className='row'+(st.id===S.nowId?' playing':'');
    const sub = st.local ? t('local')
      : [st.country, st.bitrate?st.bitrate+'k':'', (st.tags||'').split(',').slice(0,2).join(', ')].filter(Boolean).join(' · ');
    li.innerHTML=`
      <div class="ico">${st.logo?`<img src="${st.logo}" loading="lazy" decoding="async" style="width:100%;height:100%;border-radius:9px;object-fit:cover" onerror="this.replaceWith(document.createTextNode('📻'))">`:'📻'}</div>
      <div class="meta"><div class="rtitle">${esc(st.title)}</div><div class="rsub">${esc(sub)}</div></div>
      ${st.local?'':`<div class="star${isFav(st.id)?' on':''}">${isFav(st.id)?'★':'☆'}</div>`}`;
    li.querySelector('.meta').onclick=()=> play(list,i);
    li.querySelector('.ico').onclick=()=> play(list,i);
    const star=li.querySelector('.star'); if(star) star.onclick=e=>{ e.stopPropagation(); toggleFav(st); };
    ul.appendChild(li);
  });
}
function setMsg(x){ const m=$('#msg'); if(x){ m.hidden=false; m.textContent=x; } else m.hidden=true; }
const esc = s => (s||'').replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));

// ---- search row ----
let searchTimer;
$('#search').addEventListener('input', e=>{ clearTimeout(searchTimer);
  searchTimer=setTimeout(()=>{ S.q=e.target.value.trim(); loadRadio(false); }, 350); });
$('#searchBtn').onclick=()=>{ S.q=$('#search').value.trim(); loadRadio(true); };
$('#clearBtn').onclick=()=>{ $('#search').value=''; S.q=''; S.genre=''; renderGenreChips(); loadRadio(false); };
$('#randomBtn').onclick=playRandom;
$('#refreshBtn').onclick=()=> loadRadio(false, true);   // ↻ = find more stations
// infinite scroll: load more when the list nears the bottom
$('#list').addEventListener('scroll', e=>{
  if(S.tab!=='radio' || loadingMore) return;
  const el=e.target;
  if(el.scrollTop + el.clientHeight >= el.scrollHeight - 80) loadRadio(false, true);
});

// ---- URLs ----
function addUrl(test){
  const url=$('#uurl').value.trim(); if(!url) return;
  const st={id:'u_'+Date.now(), title:$('#uname').value.trim()||url, url, local:false, tags:'', country:'', bitrate:0, logo:''};
  S.urls=[st,...S.urls]; save('fg_urls',S.urls); $('#uname').value=''; $('#uurl').value=''; render();
  if(test) play(S.urls,0);
}
$('#uSave').onclick=()=>addUrl(false);
$('#uTest').onclick=()=>addUrl(true);

// ---- MP3 ----
$('#addFiles').onclick=()=> $('#filePicker').click();
$('#filePicker').onchange=e=>{
  for(const f of e.target.files)
    S.files.push({ id:'f_'+Date.now()+'_'+Math.random().toString(36).slice(2,7),
      title:f.name.replace(/\.[^.]+$/,''), url:URL.createObjectURL(f), local:true });
  render();
};

// ---- visualizer: dot-matrix like the Android app; reacts while playing. Tap to cycle modes. ----
const cv=$('#viz'), cx=cv.getContext('2d');
let vizOn=false;
const COLS=28, lev=new Array(COLS).fill(0), tgt=new Array(COLS).fill(0);
const VMODES=['Dots','Bars','Mirror'];
let vmode = Math.max(0, VMODES.indexOf(load('fg_vismode','Dots')));
cv.style.cursor='pointer';
cv.onclick=()=>{ vmode=(vmode+1)%VMODES.length; save('fg_vismode', VMODES[vmode]); toast('VIS: '+VMODES[vmode]); };
function resizeViz(){ const r=cv.getBoundingClientRect(); cv.width=Math.max(1,r.width*devicePixelRatio); cv.height=Math.max(1,r.height*devicePixelRatio); }
addEventListener('resize', resizeViz);
function colColor(frac){ // bottom green -> mid yellow -> top orange
  if(frac<0.5){ const x=frac/0.5; return `rgb(${Math.round(61+194*x)},255,${Math.round(94-20*x)})`; }
  const x=(frac-0.5)/0.5; return `rgb(255,${Math.round(255-130*x)},${Math.round(74-30*x)})`;
}
// beat engine: columns pulse together on a beat, with per-column variation, so the
// bars read as moving "to the music" — and sit flat the moment playback stops/buffers.
let beat=0, beatT=0, energy=0;
function stepLevels(){
  const playing = vizOn && !audio.paused;
  if(playing){
    energy += ((0.5+Math.random()*0.5) - energy)*0.03;
    if(--beatT<=0){ beat=1; beatT = 7+Math.floor(Math.random()*14); } else beat*=0.80;
    for(let i=0;i<COLS;i++){
      const n = Math.random();
      tgt[i] = Math.min(1, 0.10 + beat*0.75*(0.35+0.65*n) + energy*0.30*n);
    }
  } else {
    for(let i=0;i<COLS;i++) tgt[i]=0.015;
  }
  const ease = playing ? 0.40 : 0.18;
  for(let i=0;i<COLS;i++) lev[i]+=(tgt[i]-lev[i])*ease;
}
function drawViz(){
  requestAnimationFrame(drawViz);
  if(!cv.width) resizeViz();
  const w=cv.width, h=cv.height; cx.clearRect(0,0,w,h);
  stepLevels();
  const bw=w/COLS;
  if(VMODES[vmode]==='Bars' || VMODES[vmode]==='Mirror'){
    const mirror=VMODES[vmode]==='Mirror';
    for(let i=0;i<COLS;i++){
      const bh=Math.max(2, lev[i]*h);
      const g=cx.createLinearGradient(0,h,0,h-bh);
      g.addColorStop(0,colColor(0)); g.addColorStop(0.6,colColor(0.5)); g.addColorStop(1,colColor(1));
      cx.fillStyle=g;
      if(mirror){ const c=h/2, hh=lev[i]*h/2; cx.fillRect(i*bw+1, c-hh, bw-2, hh*2); }
      else cx.fillRect(i*bw+1, h-bh, bw-2, bh);
    }
  } else { // Dots matrix
    const ROWS=11, dh=h/ROWS, r=Math.min(bw,dh)*0.32;
    for(let i=0;i<COLS;i++){
      const lit=Math.round(lev[i]*ROWS);
      for(let j=0;j<ROWS;j++){
        const frac=j/(ROWS-1), on=j<lit;
        cx.beginPath();
        cx.arc(i*bw+bw/2, h-(j+0.5)*dh, r, 0, Math.PI*2);
        cx.fillStyle = on ? colColor(frac) : 'rgba(255,255,255,0.06)';
        cx.fill();
      }
    }
  }
}
drawViz();

// ---- toast ----
let toastEl;
function toast(x){
  if(!toastEl){ toastEl=document.createElement('div'); toastEl.style.cssText=
    'position:fixed;left:50%;bottom:40px;transform:translateX(-50%);background:#000c;color:#fff;padding:10px 16px;border-radius:20px;font-size:13px;z-index:9;transition:opacity .3s';
    document.body.appendChild(toastEl); }
  toastEl.textContent=x; toastEl.style.opacity='1';
  clearTimeout(toast._t); toast._t=setTimeout(()=> toastEl.style.opacity='0', 1600);
}

// ---- boot ----
applyLang();
renderCountryChips(); renderGenreChips(); resizeViz();
selectTab('radio');
