"use strict";
const $=id=>document.getElementById(id);
let translation={},state=null,locale="en",tab="times",inflight=false,dirEpoch=0,editDirty=false,tickCount=0;
const extra={
 settings:["Settings","الإعدادات","Cilësimet"],minutes:["min","دقيقة","min"],prayerLabel:["Prayer","الصلاة","Namazi"],
 macReminderHint:["Keep the app running for reminders. A sleeping Mac can miss an alert.","أبقِ التطبيق قيد التشغيل لتلقي التنبيهات. قد يفوتك التنبيه أثناء سكون جهاز Mac.","Mbaje aplikacionin të hapur për njoftimet. Kur Mac-i është në gjumë, njoftimi mund të mos shfaqet."],
 useLink:["Use this timetable","استخدم هذه المواقيت","Përdor këtë orar"],routine:["Routine","الورد","Rutina"],
 macTest:["Check Notification Center and your sound volume.","تحقّق من مركز الإشعارات ومستوى الصوت.","Kontrollo Qendrën e Njoftimeve dhe volumin."],
 macTestUnavailable:["macOS notifications aren’t available here.","إشعارات macOS غير متاحة هنا.","Njoftimet e macOS nuk janë të disponueshme këtu."],
 configSaved:["Saved","حُفظت الإعدادات","Cilësimet u ruajtën."],verifiedPin:["Map pin saved","حُفظ موقع المسجد","Vendndodhja u ruajt."],
 pinInvalid:["Enter valid latitude and longitude.","أدخل خط عرض وخط طول صحيحين.","Shkruaj gjerësinë dhe gjatësinë gjeografike të vlefshme."]
};
const langKeys=["en","ar","sq"];
const tr=(key,...vals)=>(extra[key]?.[langKeys.indexOf(locale)]??translation[key]?.[langKeys.indexOf(locale)]??key).replace(/%(\d+)\$[sd]/g,(_,n)=>vals[Number(n)-1]??"");
const label=e=>e?e.ordinal?tr("numbered_prayer",tr(e.label),e.ordinal):tr(e.label):"—";
let timeFmt,dateFmt;
function text(id,v){$(id).textContent=v}
function privacy(){return window.prayers}
function fmt(e){return e?timeFmt?.format(e.at)??"—":"—"}
function translate(){
 document.documentElement.lang=locale;
 document.documentElement.dir=locale==="ar"?"rtl":"ltr";
 for(const o of document.querySelectorAll("[data-t]"))o.textContent=tr(o.dataset.t);
}
function countdown(at){
 if(at===undefined)return "--:--:--";
 let s=Math.max(0,Math.ceil((at-Date.now())/1000));
 return [Math.floor(s/3600),Math.floor(s/60)%60,s%60].map(n=>String(n).padStart(2,"0")).join(":");
}
const groups=["morning","evening","before_sleep","after_waking","after_prayer","day_night"];
function renderState(s){
 const oldLanguage=locale;state=s;locale=langKeys.includes(s.language)?s.language:"en";
 if(oldLanguage!==locale||!timeFmt){translate();setupRoutine();}
 $("loginPanel").hidden=!s.login?.available;
 $("launchAtLogin").checked=s.login?.requested===true;
 const loginKey=s.login?.status==="error"?"mac_login_error":s.login?.status==="requires-approval"?"mac_login_approval":s.login?.enabled?"mac_login_enabled":s.login?.requested?"mac_login_not_enabled":"mac_login_disabled";
 text("loginStatus",tr(loginKey));
 const zone=s.settings.zone;
 timeFmt=new Intl.DateTimeFormat(locale==="ar"?"ar-u-nu-latn":locale,{timeZone:zone,hour:"numeric",minute:"2-digit",hour12:true});
 dateFmt=new Intl.DateTimeFormat(locale,{timeZone:zone,weekday:"short",month:"short",day:"numeric"});
 if(!editDirty&&(!$("prefs").open||!$("prefs").contains(document.activeElement))){
   $("lang").value=s.settings.language;
   $("voice").checked=s.settings.voice;
   for(const k of ["adhan","iqama"]){$(k+"Enabled").checked=s.settings[k].enabled;$(k+"Lead").value=s.settings[k].lead;}
 }
 text("location",s.mosque?.name||"Myftinia e Tiranës");
 text("sourceSummary",[s.mosque?.name,zone].filter(Boolean).join(" · "));
 $("mosqueMap").disabled=!s.mosque;
 $("mosqueMap").textContent=tr(s.mosque?.pinned?"open_maps":"search_maps");
 text("date",dateFmt.format(new Date()));
 const sync=s.status==="live"?tr("last_synced",timeFmt.format(s.loadedAt)):s.status==="cached"?tr("refresh_cached"):s.status==="noData"?tr("refresh_no_times"):tr("loading_prayers");
 text("syncState",sync+" · "+zone);
 const v=s.view, sunrise=v?.mode==="sunrise";
 $("iqamaTile").hidden=!!sunrise;$("adhanTile").classList.toggle("wide",!!sunrise);
 text("adhanKind",tr(sunrise?"until_sunrise":"next_adhan"));text("iqamaKind",tr("next_iqama"));
 text("adhanPrayer",label(v?.nextAdhan));text("iqamaPrayer",label(v?.nextIqama));
 text("adhanTime",fmt(v?.nextAdhan));text("iqamaTime",fmt(v?.nextIqama));
 text("sunrise",fmt(v?.today.sunrise));text("sunset",fmt(v?.today.sunset));
 renderTable(v); drawCountdown();
}
function renderTable(v){
 const rows=$("rows");rows.replaceChildren();
 if(!v||!v.today.adhan.length){
   const r=rows.insertRow(),c=r.insertCell();c.colSpan=3;c.textContent=tr(state?.status==="loading"?"loading_prayers":"no_times_today");return;
 }
 for(const p of ["fajr","dhuhr","asr","maghrib","isha"]){
   const adhan=v.today.adhan.filter(e=>e.label===p);
   const iqama=v.today.iqama.filter(e=>e.label===p||(p==="dhuhr"&&e.label==="jumuah"));
   const r=rows.insertRow();r.classList.toggle("match",v.mode!=="sunrise"&&[v.nextAdhan,v.nextIqama].some(e=>e?.label===p&&e.date===v.date));
   r.insertCell().textContent=tr(p);
   for(const items of [adhan,iqama]){
     const c=r.insertCell();
     if(!items.length)c.textContent="—";
     for(const e of items){const span=document.createElement("span");span.textContent=(e.label==="jumuah"?label(e)+" · ":"")+fmt(e);c.append(span);}
   }
 }
}
function drawCountdown(){
 text("adhanCount",countdown(state?.view?.nextAdhan?.at));
 text("iqamaCount",countdown(state?.view?.nextIqama?.at));
}
async function pull(){if(inflight)return;inflight=true;try{renderState(await privacy().state())}finally{inflight=false}}
async function runStatus(task,ok="configSaved",bad="switch_error_body"){
 try{const result=await task();text("prefsStatus",tr(result===false?bad:ok));return result}
 catch{text("prefsStatus",tr(bad));return false}
}
function setTab(next){
 tab=next;$("times").hidden=next!=="times";$("adhkar").hidden=next!=="adhkar";
 for(const p of ["times","adhkar"]){$(p+"Tab").classList.toggle("selected",p===next);$(p+"Tab").setAttribute("aria-pressed",String(p===next))}
 if(next==="adhkar")renderAdhkar();
}
function setupRoutine(){
 const sel=$("routine"),previous=sel.value;
 sel.replaceChildren(...groups.map((g,i)=>new Option(tr(g),String(i))));
 if(previous)sel.value=previous;if(tab==="adhkar")renderAdhkar();
}
function counterKey(){return "adhkar/"+(state?.view?.date??new Date().toISOString().slice(0,10))+"/"+$("routine").value}
function getCounts(){try{return JSON.parse(localStorage.getItem(counterKey()))??{}}catch{return {}}}
function renderAdhkar(){
 const rows=$("adhkarEntries"),routine=Number($("routine").value||0),counts=getCounts();rows.replaceChildren();
 for(const [i,e] of ADHKAR[routine].entries()){
   const row=document.createElement("section");row.className="entry";
   const p=document.createElement("p");p.lang="ar";p.dir="rtl";p.textContent=e.text;
   const buttons=document.createElement("div");buttons.className="actions";
   const b=document.createElement("button"),source=document.createElement("button");source.className="link";source.textContent=e.source;
   source.onclick=()=>privacy().openAdhkar(e.key);
   const paint=()=>{b.textContent=tr((counts[i]||0)>=e.count?"count_done":"count_progress",counts[i]||0,e.count);b.classList.toggle("complete",(counts[i]||0)>=e.count);};
   b.onclick=()=>{counts[i]=Math.min(e.count,(counts[i]||0)+1);try{localStorage.setItem(counterKey(),JSON.stringify(counts));}catch{}paint();};
   paint();buttons.append(b,source);row.append(p,buttons);rows.append(row);
 }
}
function fill(sel,placeholder,rows=[]){sel.replaceChildren(new Option(tr(placeholder),""),...rows.map(x=>new Option(x.name,String(x.id))));sel.disabled=!rows.length}
async function directory(k,c,m){return await privacy().directory(k,c,m)}
async function countries(){
 const p=$("directoryPanel");p.hidden=!p.hidden;if(p.hidden)return;
 if($("country").options.length>1)return;
 fill($("country"),"load_countries");
 try{fill($("country"),"choose_country",await directory("countries"));}catch{fill($("country"),"load_dir_error")}
}
async function cities(){
 const epoch=++dirEpoch,c=Number($("country").value);fill($("city"),"load_cities");fill($("mosque"),"choose_mosque");$("useDirectory").disabled=true;
 if(!c){fill($("city"),"choose_city");return;}
 if($("country").selectedOptions[0]?.textContent==="Albania")$("zone").value="Europe/Tirane";
 else $("zone").value="";
 try{const r=await directory("cities",c);if(epoch===dirEpoch)fill($("city"),r.length?"choose_city":"no_listed",r)}catch{if(epoch===dirEpoch)fill($("city"),"load_dir_error")}
}
async function mosques(){
 const epoch=++dirEpoch,c=Number($("country").value),m=Number($("city").value);
 fill($("mosque"),"load_mosques");$("useDirectory").disabled=true;
 if(!c||!m){fill($("mosque"),"choose_mosque");return}
 try{const r=await directory("mosques",c,m);if(epoch===dirEpoch)fill($("mosque"),r.length?"choose_mosque":"no_listed",r)}catch{if(epoch===dirEpoch)fill($("mosque"),"load_dir_error")}
}
function bind(id,callback){$(id).addEventListener("click",callback)}
function applySettings(){
 let v={language:$("lang").value,voice:$("voice").checked};
 for(const k of ["adhan","iqama"]){
   if(!$(k+"Lead").checkValidity()||!$(k+"Lead").value){text("prefsStatus",tr("lead_error"));return}
   v[k]={lead:Number($(k+"Lead").value),enabled:$(k+"Enabled").checked};
 }
 editDirty=false;runStatus(()=>privacy().settings(v));
}
async function setup(){
 translation=await privacy().translations();
 const opts=[...new Set(["Europe/Tirane",Intl.DateTimeFormat().resolvedOptions().timeZone,...(Intl.supportedValuesOf?.("timeZone")??[])])];
 $("zones").replaceChildren(...opts.map(z=>{const option=document.createElement("option");option.value=z;return option}));
 bind("timesTab",()=>setTab("times"));bind("adhkarTab",()=>setTab("adhkar"));
 $("routine").onchange=renderAdhkar;
 bind("resetAdhkar",()=>{localStorage.removeItem(counterKey());renderAdhkar()});
 bind("refresh",async()=>{await privacy().refresh();await pull()});
 bind("source",()=>privacy().openSource());
 bind("mosqueMap",()=>privacy().map());
 bind("openPrefs",()=>{$("zone").value=state?.settings.zone??"Europe/Tirane";$("prefs").showModal();});
 bind("closePrefs",()=>$("prefs").close());
 for(const id of ["lang","voice","adhanEnabled","iqamaEnabled","adhanLead","iqamaLead"]){
  $(id).oninput=()=>{editDirty=true};$(id).onchange=applySettings;
 }
 $("launchAtLogin").onchange=()=>runStatus(()=>privacy().loginAtStartup($("launchAtLogin").checked),"configSaved","mac_login_error");
 bind("testA",()=>runStatus(()=>privacy().test("adhan"),"macTest","macTestUnavailable"));
 bind("testI",()=>runStatus(()=>privacy().test("iqama"),"macTest","macTestUnavailable"));
 bind("useLink",()=>runStatus(()=>privacy().source($("mosqueLink").value.trim(),$("zone").value.trim()),"switched"));
 bind("directory",countries);$("country").onchange=cities;$("city").onchange=mosques;
 $("mosque").onchange=()=>{$("useDirectory").disabled=!$("mosque").value};
 bind("useDirectory",()=>runStatus(()=>privacy().source($("mosque").value,$("zone").value.trim()),"switched"));
 bind("savePin",()=>{let p=$("pin").value.trim().split(",").map(s=>s.trim());if(p.length!==2||p.some(s=>!s)){text("prefsStatus",tr("pinInvalid"));return;}runStatus(()=>privacy().pin(p.map(Number)),"verifiedPin","pinInvalid");});
 bind("removePin",()=>runStatus(()=>privacy().pin(null)));
 privacy().onState(renderState);
 await pull();
 setInterval(()=>{
   drawCountdown();
   if(++tickCount%10===0||[state?.view?.nextAdhan,state?.view?.nextIqama].some(e=>e&&e.at<=Date.now()))pull().catch(()=>{});
 },1000);
 document.addEventListener("visibilitychange",()=>{if(!document.hidden)pull().catch(()=>{})});
}
setup().catch(()=>text("syncState","Couldn’t start the app. Quit and reopen it."));
