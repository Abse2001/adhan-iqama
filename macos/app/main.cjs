"use strict";
const {app,BrowserWindow,Tray,Menu,Notification,nativeImage,ipcMain,shell,powerMonitor,session,screen}=require("electron");
const fs=require("node:fs"), path=require("node:path");
const {execFile}=require("node:child_process");
const {randomUUID}=require("node:crypto");
const time=require("./timing.cjs");
const words=require("./translations.json");
const {createPopover}=require("./popover.cjs");
const {createLifecycle}=require("./lifecycle.cjs");
const isMac=process.platform==="darwin";
const pins={
 "3b537010-3117-486e-aac4-3fc866aff08c":[41.34299,19.86026],
 "9255ed19-371d-4099-b692-212e7acf2716":[41.32085,19.85449],
 "04c2bc4a-1fc8-47a8-8f86-0b25989dd43d":[41.3390246,19.8262937],
 "a2d5c287-78e2-4f32-b672-9cb14f1fba1f":[41.3425217,19.8055923],
 "a8e7fe23-d0ca-4057-b66d-ebb37956fa19":[41.3909,19.6552]
};
app.setName("Adhan & Iqama");
app.setPath("userData",path.join(app.getPath("appData"),"Adhan and Iqama"));
const filepath=()=>path.join(app.getPath("userData"),"settings.json");
const cachepath=()=>path.join(app.getPath("userData"),"timetable.json");
const now=()=>Date.now();
const day=86400000;
const defaults=()=>({id:time.DEFAULT_ID,zone:time.DEFAULT_ZONE,language:"system",adhan:{enabled:true,lead:15,atTime:false},iqama:{enabled:true,lead:15,atTime:false},voice:true,launchAtLogin:false,mapPins:{},sent:{}});
let cfg=defaults(),table=null,loadedAt=0,status="loading",win,tray,locked,refreshTask=null,sourceGeneration=0,previous=now(),popover,lifecycle,loginError=false;
const dirs=new Map(),notices=new Set();
const defaultZone=()=>Intl.DateTimeFormat().resolvedOptions().timeZone;
const audioQueue=[];
let soundRunning=false;
function fileRead(f){try{return JSON.parse(fs.readFileSync(f,"utf8"))}catch{return null}}
function save(f,value){
 fs.mkdirSync(path.dirname(f),{recursive:true,mode:0o700});
 const tmp=f+"."+randomUUID()+".tmp";
 try{fs.writeFileSync(tmp,JSON.stringify(value),{mode:0o600});fs.renameSync(tmp,f)}
 finally{try{fs.unlinkSync(tmp)}catch{}}
}
function getLang(){const v=(cfg.language==="system"?app.getLocale():cfg.language).toLowerCase().split(/[-_]/)[0];return ["ar","sq"].includes(v)?v:"en"}
function tr(k,...args){const i=["en","ar","sq"].indexOf(getLang());return (words[k]?.[i]??k).replace(/%(\d+)\$[sd]/g,(_,n)=>args[Number(n)-1]??"")}
function label(e){return e?e.ordinal?tr("numbered_prayer",tr(e.label),e.ordinal):tr(e.label):"—"}
function timeLabel(e){return new Intl.DateTimeFormat(getLang()==="ar"?"ar-u-nu-latn":getLang(),{timeZone:cfg.zone,hour:"numeric",minute:"2-digit",hour12:true}).format(e.at)}
function config(saved){
 const base=defaults();if(!saved||typeof saved!=="object")return base;
 if(typeof saved.id==="string"&&time.ID.test(saved.id)&&time.validZone(saved.zone)){base.id=saved.id;base.zone=saved.zone}
 for(const k of ["adhan","iqama"]){const c=saved[k];if(c&&Number.isInteger(c.lead)&&c.lead>=1&&c.lead<=120)base[k]={lead:c.lead,enabled:c.enabled===true,atTime:false}}
 if(["system","en","ar","sq"].includes(saved.language))base.language=saved.language;
 if(typeof saved.voice==="boolean")base.voice=saved.voice;
 if(typeof saved.launchAtLogin==="boolean")base.launchAtLogin=saved.launchAtLogin;
 if(saved.mapPins&&typeof saved.mapPins==="object")for(const [id,pin] of Object.entries(saved.mapPins))if(time.ID.test(id)&&validPin(pin))base.mapPins[id]=pin;
 if(saved.sent&&typeof saved.sent==="object")for(const [key,v] of Object.entries(saved.sent))if(Number.isFinite(v)&&v>now()-3*day&&key.length<150)base.sent[key]=v;
 return base;
}
function settings(){return {language:cfg.language,adhan:cfg.adhan,iqama:cfg.iqama,voice:cfg.voice,id:cfg.id,zone:cfg.zone}}
function loginSettings(){
 if(!isMac)return {available:false};
 try{
  const item=app.getLoginItemSettings({type:"mainAppService"});
  return {available:app.isPackaged,requested:cfg.launchAtLogin,enabled:item.openAtLogin===true,status:loginError?"error":item.status,wasOpenedAtLogin:item.wasOpenedAtLogin===true};
 }catch{return {available:app.isPackaged,requested:cfg.launchAtLogin,enabled:false,status:"error"}}
}
function setLaunchAtLogin(enabled){
 if(!isMac||!app.isPackaged||typeof enabled!=="boolean")return false;
 // Persist the preference, but report the OS registration separately: macOS can
 // require approval or silently refuse an unsigned/unnotarized login item.
 const updated={...cfg,launchAtLogin:enabled};save(filepath(),updated);cfg=updated;
 try{app.setLoginItemSettings({type:"mainAppService",openAtLogin:enabled});loginError=false}catch{loginError=true}
 emit();return !loginError;
}
function emit(){popover?.update();if(win&&!win.isDestroyed()){win.webContents.send("snapshot",snapshot())}}
function snapshot(){
 const active=table&&now()-loadedAt<=7*day;
 return {settings:settings(),login:loginSettings(),language:getLang(),defaultZone:defaultZone(), status:(!active&&status!=="loading")?"noData":status,loadedAt,mosque:table&&{name:table.name,city:table.city,country:table.country,pinned:!!(cfg.mapPins[cfg.id]||pins[cfg.id])},view:active?time.view(table,now()):null};
}
async function jsonAt(relative,limit=2000000){
 const r=await fetch(time.HOST+relative,{signal:AbortSignal.timeout(14000),redirect:"error",headers:{Accept:"application/json"}});
 if(!r.ok||!r.body)throw Error("Feed unavailable");
 const reader=r.body.getReader();let size=0;const parts=[];
 try{for(;;){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>limit)throw Error("Response too large");parts.push(Buffer.from(value));}}
 finally{await reader.cancel().catch(()=>{});}
 const d=JSON.parse(Buffer.concat(parts).toString("utf8"));if(d.hasError)throw Error("Feed returned an error");return d;
}
async function sync(){
 if(refreshTask)return refreshTask;
 const gen=sourceGeneration,id=cfg.id,z=cfg.zone;
 status=table?"cached":"loading";emit();
 const task=(async()=>{
   try{const data=await jsonAt("/api/TimingsInfoScreen/GetMasjidMultipleTimings?GuidId="+id);
    const parsed=time.parse(data,id,z);
    if(gen!==sourceGeneration)return false;
    const ts=now();save(cachepath(),{id,zone:z,at:ts,data});table=parsed;loadedAt=ts;status="live";emit();return true;
   }catch{if(gen===sourceGeneration){status=table?"cached":"noData";emit()}return false}
 })();
 refreshTask=task;try{return await task}finally{if(refreshTask===task)refreshTask=null}
}
async function setSource(id,zone){
 if(typeof id!=="string"||!time.ID.test(id)||!time.validZone(zone))throw Error("Invalid mosque or time zone");
 const gen=++sourceGeneration;refreshTask=null;
 try{
   const data=await jsonAt("/api/TimingsInfoScreen/GetMasjidMultipleTimings?GuidId="+id);
   const parsed=time.parse(data,id,zone),sample=time.view(parsed,now());
   if(!sample.today.adhan.length||!sample.today.iqama.length)throw Error("Missing published adhan or iqama");
   if(gen!==sourceGeneration)return false;
   const ts=now(),updated={...cfg,id,zone};
   save(cachepath(),{id,zone,at:ts,data});save(filepath(),updated);
   cfg=updated;table=parsed;loadedAt=ts;previous=ts;status="live";emit();return true;
 }catch{if(gen===sourceGeneration){emit()}return false}
}
function validPin(p){return Array.isArray(p)&&p.length===2&&p.every(Number.isFinite)&&Math.abs(p[0])<=90&&Math.abs(p[1])<=180&&(p[0]!==0||p[1]!==0)}
const mapsRoot="https://www.google.com/maps/";
function showMap(findNearby=false){
 const p=cfg.mapPins[cfg.id]||pins[cfg.id];
 if(findNearby)return shell.openExternal(mapsRoot+"search/?api=1&query="+encodeURIComponent(tr("nearby_query")));
 if(!table)return;
 if(validPin(p))return shell.openExternal(mapsRoot+"dir/?api=1&destination="+encodeURIComponent(p.join(",")));
 const n=table.name,c=table.city,y=table.country;
 const query=[/(xham|mosqu|masjid|camii|مسجد|جامع)/i.test(n)||cfg.id===time.DEFAULT_ID?n:(y==="Albania"?"Xhamia ":"Mosque ")+n,c,y].filter(Boolean).join(", ");
 return shell.openExternal(mapsRoot+"search/?api=1&query="+encodeURIComponent(query));
}
function playNext(){
 if(soundRunning||!audioQueue.length)return;
 const f=audioQueue.shift();
 soundRunning=true;execFile("/usr/bin/afplay",[f],{timeout:15000},()=>{soundRunning=false;playNext()});
}
function fallbackMacNotice(title,body){
 if(process.platform!=="darwin")return false;
 const src='on run argv\n display notification (item 2 of argv) with title (item 1 of argv)\nend run';
 execFile("/usr/bin/osascript",["-e",src,title,body],{timeout:8000},()=>{});
 return true;
}
function alertFor(e,lead,test=false){
 const title=test?tr("test_title",tr(e.kind)):tr(e.kind+"_in",lead);
 const body=test?tr("test_body"):label(e)+" · "+timeLabel(e);
 const voice=process.platform==="darwin"&&cfg.voice;
 if(Notification.isSupported()){
  const n=new Notification({title,body,silent:voice});
  notices.add(n);n.on("click",show);n.once("close",()=>notices.delete(n));n.once("failed",()=>{notices.delete(n);fallbackMacNotice(title,body)});
  try{n.show()}catch{if(!fallbackMacNotice(title,body))return false}
  setTimeout(()=>notices.delete(n),120000).unref();
 }else if(!fallbackMacNotice(title,body))return false;
 const audio=path.join(__dirname,"sounds","reminder_"+e.label+".mp3");
 if(voice&&/^(fajr|dhuhr|asr|maghrib|isha|jumuah)$/.test(e.label)){audioQueue.push(audio);playNext()}
 return true;
}
function tick(){
 const t=now();const from=Math.max(previous,t-90000);previous=t;
 if(!table||t-loadedAt>7*day||from>=t)return;
 const due=time.reminders(table,from,t,cfg);let changed=false;
 for(const r of due)if(!cfg.sent[r.id]){
    if(alertFor(r.e,r.lead)){cfg.sent[r.id]=t;changed=true}
 }
 if(changed){for(const [key,v] of Object.entries(cfg.sent))if(v<t-3*day)delete cfg.sent[key];try{save(filepath(),cfg)}catch{}}
}
function show(){lifecycle?.show()}
function makeWindow(){
 win=new BrowserWindow({title:"Adhan & Iqama",width:900,height:765,minWidth:520,minHeight:590,backgroundColor:"#101e27",show:false,webPreferences:{preload:path.join(__dirname,"preload.cjs"),sandbox:true,contextIsolation:true,nodeIntegration:false,spellcheck:false}});
 win.webContents.setWindowOpenHandler(()=>({action:"deny"}));
 win.webContents.on("will-navigate",e=>e.preventDefault());
 lifecycle.attach(win);
 win.loadFile(path.join(__dirname,"index.html"));
}
function handle(name,f){ipcMain.handle(name,(ev,...params)=>{const frame=win?.webContents?.mainFrame;if(!frame||ev.sender!==win.webContents||ev.senderFrame?.routingId!==frame.routingId||ev.senderFrame?.processId!==frame.processId)throw Error("Invalid request");return f(...params);});}
async function list(kind,country,city){
 const valid=n=>Number.isSafeInteger(n)&&n>0&&n<1000000;
 const p=kind==="countries"?"/api/Country/GetAllCountries":kind==="cities"&&valid(country)?"/api/City/GetCitiesByCountryId?CountryId="+country:kind==="mosques"&&valid(country)&&valid(city)?"/api/Masjid/SearchMasjidByLocation?CountryId="+country+"&CityId="+city:null;
 if(!p)throw Error("Invalid directory choice");
 if(dirs.has(p))return dirs.get(p);
 const d=await jsonAt(p),rows=Array.isArray(d.model)?d.model:[];
 const result=rows.slice(0,6000).flatMap(x=>{
   const id=kind==="mosques"?x?.guidId?.toLowerCase():x?.id;const name=String(x?.name||"").trim().slice(0,100);
   return (kind==="mosques"?typeof id==="string"&&time.ID.test(id):valid(id))&&name?[{id,name}]:[];
 }).sort((a,b)=>a.name.localeCompare(b.name));
 if(dirs.size>40)dirs.clear();dirs.set(p,result);return result;
}
locked=app.requestSingleInstanceLock();
if(!locked)app.quit();else{
 app.on("before-quit",()=>{app.isQuitting=true});
 lifecycle=createLifecycle({app,platform:process.platform,getWindow:()=>win,makeWindow,beforeShow:()=>popover?.hide()});
 app.whenReady().then(()=>{
   session.defaultSession.setPermissionRequestHandler((_w,_p,cb)=>cb(false));
   session.defaultSession.setPermissionCheckHandler(()=>false);
   cfg=config(fileRead(filepath()));
   const stored=fileRead(cachepath());
   if(stored?.id===cfg.id&&stored?.zone===cfg.zone&&Number.isFinite(stored?.at)&&stored.at<=now()&&now()-stored.at<=7*day){try{table=time.parse(stored.data,cfg.id,cfg.zone);loadedAt=stored.at;status="cached"}catch{}}
   handle("state",snapshot);
   handle("login-at-startup",setLaunchAtLogin);
   handle("translations",()=>words);
   handle("sync",sync);
   handle("settings",(v)=>{
     if(!v||typeof v!=="object")return false;
     const updated=config({...cfg,language:v.language,voice:v.voice,adhan:v.adhan,iqama:v.iqama});
     save(filepath(),updated);cfg=updated;previous=now();emit();return true;
   });
   handle("source",(value,zone)=>setSource(time.parseLink(value)??value,zone));
   handle("directory",list);
   handle("map",showMap);
   handle("map-pin",(p)=>{
     if(p!==null&&!validPin(p))return false;
     if(p===null)delete cfg.mapPins[cfg.id];else cfg.mapPins[cfg.id]=p;
     save(filepath(),cfg);emit();return true;
   });
   handle("open-source",()=>shell.openExternal(time.HOST+"/timingscreen/"+cfg.id));
   handle("adhkar-source",(key)=>{
     if(typeof key==="string"&&/^(bukhari|muslim|abudawud|tirmidhi):[0-9]+[a-z]?$/.test(key))return shell.openExternal("https://sunnah.com/"+key);
   });
   handle("test",(kind)=>{
     if(!["adhan","iqama"].includes(kind))return false;
     return alertFor({kind,label:"dhuhr",at:now(),ordinal:0},0,true);
   });
   tray=new Tray(nativeImage.createFromPath(path.join(__dirname,"PrayerTemplate.png")));
   tray.setToolTip("Adhan & Iqama");
   popover=createPopover({BrowserWindow,screen,tray,ipcMain,app,path:__dirname,
     state:()=>{
       const s=snapshot(),t=now();
       return {...s,now:t,countdowns:s.view?time.nextPrayers(table,t):null};
     },words,show,sync});
   const menu=()=>Menu.buildFromTemplate([{label:tr("popover_open"),click:show},{label:tr("refresh"),click:sync},{type:"separator"},{role:"quit",label:tr("popover_quit")}]);
   tray.on("click",()=>popover.toggle());
   tray.on("right-click",()=>{popover.hide();tray.popUpContextMenu(menu())});
   tray.setIgnoreDoubleClickEvents(true);
   lifecycle.start({background:isMac&&(loginSettings().wasOpenedAtLogin||(process.argv??[]).includes("--background"))});
   const clock=()=>{try{tick()}catch{}finally{popover.update()}};
   setInterval(clock,1000);setInterval(sync,45*60000);
   powerMonitor.on("resume",()=>{clock();sync()});
   sync();
 });
}
