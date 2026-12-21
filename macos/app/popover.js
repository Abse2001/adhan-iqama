"use strict";
(async()=>{
 const api=window.popover,words=await api.translations();
 let current;
 const $=id=>document.getElementById(id);
 const tr=(key,...args)=>(words[key]?.[["en","ar","sq"].indexOf(current.language)]??key).replace(/%(\d+)\$[sd]/g,(_,n)=>args[Number(n)-1]??"");
 const label=e=>e.ordinal?tr("numbered_prayer",tr(e.label),e.ordinal):tr(e.label);
 function render(s){
  current=s;document.documentElement.lang=s.language;document.documentElement.dir=s.language==="ar"?"rtl":"ltr";
  document.title=tr("app_name");$("title").textContent=tr("app_name");
  for(const key of ["open","close","quit"]){$(key).setAttribute("aria-label",tr("popover_"+key));if(key!=="close")$(key).textContent=tr("popover_"+key)}
  $("refresh").textContent=tr("refresh");$("mosque").textContent=s.mosque?.name??"";
  $("mosque").title=[s.mosque?.name,s.settings.zone].filter(Boolean).join(" · ");
  $("status").textContent=!s.countdowns?tr(s.status==="loading"?"loading_prayers":"no_recent_table"):s.settings.zone;
  for(const kind of ["adhan","iqama"]){
   const event=s.countdowns?.[kind==="adhan"?"nextAdhan":"nextIqama"];
   $(kind+"Heading").textContent=tr("next_"+kind);
   $(kind+"Prayer").textContent=event?label(event):tr("no_upcoming");
   const time=$(kind+"Time"),count=$(kind+"Count");
   time.textContent="";time.removeAttribute("datetime");count.textContent="";
   if(event){
    const locale=s.language==="ar"?"ar-u-nu-latn":s.language;
    const date=new Intl.DateTimeFormat(locale,{timeZone:s.settings.zone,month:"short",day:"numeric"}).format(event.at);
    time.textContent=date+" · "+new Intl.DateTimeFormat(locale,{timeZone:s.settings.zone,hour:"numeric",minute:"2-digit",hour12:true}).format(event.at);
    time.dateTime=new Date(event.at).toISOString();
    const seconds=Math.max(0,Math.ceil((event.at-s.now)/1000));
    count.textContent=[Math.floor(seconds/3600),Math.floor(seconds/60)%60,seconds%60].map(v=>String(v).padStart(2,"0")).join(":");
   }
   count.setAttribute("aria-label",tr("popover_remaining")+": "+count.textContent);
  }
 }
 api.onState(render);
 api.onHidden(()=>{for(const kind of ["adhan","iqama"])$(kind+"Count").textContent=""});
 for(const key of ["open","close","refresh","quit"])$(key).addEventListener("click",()=>api[key]().catch(()=>{}));
 document.addEventListener("keydown",e=>{if(e.key==="Escape")api.close()});
 render(await api.state());
})().catch(()=>{document.getElementById("status").textContent="Unable to load / تعذر التحميل / Nuk u ngarkua"});
