"use strict";
const HOST="https://time.my-masjid.com";
const DEFAULT_ID="4d3fbf36-305d-4e61-ab88-8574c004732c";
const DEFAULT_ZONE="Europe/Tirane";
const ID=/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
const PRAYERS=[["fajr","fajr"],["zuhr","dhuhr"],["asr","asr"],["maghrib","maghrib"],["isha","isha"]];
const dayFormat=new Map();
function formatter(z){if(!dayFormat.has(z))dayFormat.set(z,new Intl.DateTimeFormat("en-GB",{timeZone:z,year:"numeric",month:"2-digit",day:"2-digit",hour:"2-digit",minute:"2-digit",second:"2-digit",hourCycle:"h23"}));return dayFormat.get(z)}
function part(t,z){return Object.fromEntries(formatter(z).formatToParts(t).filter(x=>x.type!=="literal").map(x=>[x.type,Number(x.value)]))}
function iso({year,month,day}){return [year,String(month).padStart(2,"0"),String(day).padStart(2,"0")].join("-")}
function onDate(t,z){return iso(part(t,z))}
function utc(d){return Date.parse(d+"T00:00:00Z")}
function shift(d,n){return new Date(utc(d)+n*86400000).toISOString().slice(0,10)}
function localTime(text){if(typeof text!=="string"||!/^([01]?\d|2[0-3]):[0-5]\d(?::[0-5]\d)?$/.test(text))return null;const [h,m]=text.split(":").map(Number);return h*60+m}
function toEpoch(date,minutes,zone){
 const q=utc(date)+minutes*60000;
 let at=q;
 for(let i=0;i<5;i++){const p=part(at,zone);const got=Date.UTC(p.year,p.month-1,p.day,p.hour,p.minute,p.second);
   if(got===q)return at;at+=q-got;}
 return null;
}
function validZone(zone){try{return typeof zone==="string"&&zone.length<90&&!!formatter(zone)}catch{return false}}
function parseLink(raw){try{const u=new URL(raw.trim());const m=/^\/timingscreen\/([^/]+)\/?$/.exec(u.pathname);if(u.origin!==HOST||u.username||u.password||!m)return null;const id=m[1].toLowerCase();return ID.test(id)?id:null}catch{return null}}
function parse(raw,id,zone){
 if(!ID.test(id)||!validZone(zone)||!raw||raw.hasError||raw.model?.masjidDetails?.guidId?.toLowerCase()!==id||!Array.isArray(raw.model?.salahTimings)||!raw.model.salahTimings.length||raw.model.salahTimings.length>366)throw Error("Invalid timetable");
 const m=raw.model,d=m.masjidDetails,s=m.masjidSettings??{}, days=new Map();
 for(const row of m.salahTimings){const {month,day}=row??{};if(!Number.isInteger(day)||!Number.isInteger(month)||month<1||month>12||day<1||day>new Date(Date.UTC(2024,month,0)).getUTCDate()||days.has(month+"/"+day))throw Error("Invalid timetable day");days.set(month+"/"+day,row);}
 const sorted=v=>[...new Set(v)].sort((a,b)=>a-b);
 const sessions=s.showJumahTime?(s.enableMultipleSalahTimings?(Array.isArray(m.jumahSalahIqamahTimings)?m.jumahSalahIqamahTimings:[]).map(x=>localTime(x?.iqamahTime)).filter(x=>x!==null&&x>0):[]):[];
 const single=localTime(s.jumahTime);
 if(s.showJumahTime&&!sessions.length&&single)sessions.push(single);
 return {id,zone,name:String(d.plDisplayName||d.name||"My Masjid").slice(0,120),city:String(d.city||"").slice(0,100),country:String(d.country||"").slice(0,100),days,sessions:sorted(sessions),published:s.standardIqamahCalculation!==false,offsets:m.iqamahTimings??{}};
}
function timetable(table,date){
 const dateAt=new Date(utc(date)),row=table.days.get((dateAt.getUTCMonth()+1)+"/"+dateAt.getUTCDate());
 const adhan=[],iqama=[],z=table.zone;
 if(!row)return {adhan,iqama,sunrise:null,sunset:null};
 const starts=(field,what)=>[...new Set((Array.isArray(row[field])?row[field]:[]).map(e=>localTime(e?.[what])).filter(x=>x!==null&&x>0))].sort((a,b)=>a-b);
 const make=(m,index,label,kind)=>{const at=toEpoch(date,m,z);return at===null?null:{at,kind,label,date,key:[date,kind,label,index].join("/"),ordinal:index+1};};
 const append=(dest,times,label,kind)=>times.forEach((m,j)=>{const e=make(m,j,label,kind);if(e)dest.push({...e,ordinal:times.length>1?j+1:0})});
 for(const [field,label] of PRAYERS){const a=starts(field,"salahTime");
   append(adhan,a,label,"adhan");
   if(field==="zuhr"&&dateAt.getUTCDay()===5&&table.sessions.length){append(iqama,table.sessions,"jumuah","iqama");continue;}
   const raw=table.offsets[field];const off=raw===null||raw===undefined||raw===""?NaN:Number(raw);
   append(iqama,table.published?starts(field,"iqamahTime"):(Number.isInteger(off)&&off>=0&&off<1440?a.map(t=>t+off):[]),label,"iqama");
 }
 adhan.sort((a,b)=>a.at-b.at);iqama.sort((a,b)=>a.at-b.at);
 const boundary=(field,label)=>{const t=starts(field,"salahTime");return t.length===1?{...make(t[0],0,label,"solar"),ordinal:0}:null};
 return {adhan,iqama,sunrise:boundary("shouruq","sunrise"),sunset:boundary("maghrib","sunset")};
}
function dayRange(table,now){const date=onDate(now,table.zone);return [-1,0,1].map(n=>timetable(table,shift(date,n)))}
function view(table,now){
 const day=dayRange(table,now),today=day[1];
 const next=(kind)=>day.flatMap(x=>x[kind]).filter(x=>x.at>now).sort((a,b)=>a.at-b.at)[0]??null;
 const f=today.iqama.filter(x=>x.label==="fajr").at(-1)??today.adhan.filter(x=>x.label==="fajr").at(-1);
 const sunriseMode=!!(f&&today.sunrise&&now>=f.at&&now<today.sunrise.at);
 return {date:onDate(now,table.zone), mode:sunriseMode?"sunrise":"prayer", nextAdhan:sunriseMode?today.sunrise:next("adhan"),nextIqama:sunriseMode?null:next("iqama"),today};
}
// Prayer-only countdowns remain independent of the main window's sunrise view.
function nextPrayers(table,now){
 const days=dayRange(table,now);
 const next=kind=>days.flatMap(d=>d[kind]).filter(e=>e.at>now).sort((a,b)=>a.at-b.at)[0]??null;
 return {nextAdhan:next("adhan"),nextIqama:next("iqama")};
}
function remaining(at,now){let s=Math.max(0,Math.ceil((at-now)/1000));return [Math.floor(s/3600),Math.floor(s/60)%60,s%60].map(t=>String(t).padStart(2,"0")).join(":")}
function reminders(table,from,to,settings){
 if(to<=from)return [];
 const days=dayRange(table,to);
 const out=[];
 for(const [kind,config] of [["adhan",settings.adhan],["iqama",settings.iqama]]){
   for(const e of days.flatMap(d=>d[kind])){
     for(const [lead,enabled] of [[config.lead,config.enabled],[0,config.atTime]]){
       const when=e.at-lead*60000;
       if(enabled&&when>from&&when<=to&&(lead===0||e.at>to))out.push({when,e,lead,id:table.id+":"+e.key+":"+lead});
     }
   }
 }
 return out.sort((a,b)=>a.when-b.when||a.id.localeCompare(b.id));
}
module.exports={HOST,DEFAULT_ID,DEFAULT_ZONE,ID,parseLink,validZone,parse,onDate,shift,localTime,toEpoch,timetable,view,nextPrayers,remaining,reminders};
