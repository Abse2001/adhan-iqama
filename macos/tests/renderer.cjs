"use strict";
const assert=require("node:assert/strict");
const {chromium}=require(process.env.PLAYWRIGHT_CORE||"playwright-core");
const {pathToFileURL}=require("node:url");
const path=require("node:path");
const https=require("../app/timing.cjs"), words=require("../app/translations.json");
const feed=require("../tests/timetable-fixture.json");
const saved={id:https.DEFAULT_ID,zone:https.DEFAULT_ZONE,language:"en",adhan:{lead:15,enabled:true},iqama:{lead:15,enabled:true},voice:true};
const t=Date.parse("2026-12-11T05:05:00+01:00");
const table=https.parse(feed,saved.id,saved.zone);
const state={login:{available:true,requested:false,enabled:false,status:"not-registered"},settings:saved,language:"en",loadedAt:t-5000,status:"live",mosque:{name:table.name,city:table.city,pinned:false},view:https.view(table,t)};
const sunriseTime=https.timetable(table,"2026-12-11").sunrise.at;
(async()=>{
const b=await chromium.launch({executablePath:process.env.CHROMIUM||"/usr/bin/chromium",headless:true,args:["--no-sandbox","--disable-dev-shm-usage"]});
try{
 const p=await b.newPage({viewport:{width:900,height:765}});
 const errors=[];p.on("pageerror",e=>errors.push(e.message));
 await p.clock.install({time:t});
 await p.addInitScript(({base,words})=>{
   window.testAlerts=[];window.loginRequests=[];window.state=base;
   let cb;
   window.prayers={
     state:async()=>window.state,translations:async()=>words,
     onState:f=>{cb=f;window.pushState=d=>{window.state=d;cb(d)}},
     refresh:async()=>true,
     loginAtStartup:async enabled=>{window.loginRequests.push(enabled);window.state.login={available:true,requested:enabled,enabled:!window.loginShouldFail&&enabled,status:window.loginShouldFail?"error":enabled?"enabled":"not-registered"};cb(window.state);return !window.loginShouldFail},
     settings:async x=>{window.state={...window.state,settings:{...window.state.settings,...x},language:x.language};cb(window.state);return true},
     test:async k=>{window.testAlerts.push(k);return true}, directory:async k=>k==="countries"?[{id:5,name:"Albania"}]:k==="cities"?[{id:6,name:"Tirana"}]:[{id:base.settings.id,name:"Myftinia"}],
     source:async (value,zone)=>{window.chosen=[value,zone];return true},pin:async()=>true,openAdhkar:async()=>true,openSource:async()=>true,map:async()=>true,
   };
 },{base:state,words});
 await p.goto(pathToFileURL(path.join(__dirname,"../app/index.html")).href);
 await p.locator("#adhanPrayer").filter({hasText:"Fajr"}).waitFor();
 assert.match(await p.locator("#adhanTime").textContent(),/AM/);
 const before=await p.locator("#adhanCount").textContent();
 await p.clock.runFor(2100);
 assert.notEqual(await p.locator("#adhanCount").textContent(),before);
 assert.equal(await p.locator("#rows tr").count(),5);
 assert.match(await p.locator("#rows tr").nth(1).textContent(),/Dhuhr.*Jumu’ah/);
 await p.screenshot({path:"cache/mac-prayer-preview.png"});
 await p.locator("#openPrefs").click();
 assert.equal(await p.locator("#loginPanel").isVisible(),true);
 await p.locator("#launchAtLogin").check();
 assert.deepEqual(await p.evaluate(()=>window.loginRequests),[true]);
 assert.match(await p.locator("#loginStatus").textContent(),/Enabled in macOS/);
 await p.evaluate(()=>window.pushState({...window.state,login:{...window.state.login,status:"requires-approval",enabled:false}}));
 assert.match(await p.locator("#loginStatus").textContent(),/Approval is required/);
 await p.evaluate(()=>{window.loginShouldFail=true});await p.locator("#launchAtLogin").uncheck();
 assert.match(await p.locator("#loginStatus").textContent(),/Could not update/);
 await p.evaluate(()=>{window.loginShouldFail=false});
 await p.locator("#adhanLead").fill("10");
 await p.locator("#adhanLead").press("Tab");
 assert.equal(await p.evaluate(()=>window.state.settings.adhan.lead),10);
 await p.locator("#testA").click();await p.locator("#testI").click();
 assert.deepEqual(await p.evaluate(()=>window.testAlerts),["adhan","iqama"]);
 await p.locator("#directory").click();
 await p.locator("#country").selectOption("5");await p.locator("#city").selectOption("6");
 await p.locator("#mosque").selectOption(saved.id);await p.locator("#useDirectory").click();
 assert.deepEqual(await p.evaluate(()=>window.chosen),[saved.id,"Europe/Tirane"]);
 await p.locator("#lang").selectOption("ar");
 assert.equal(await p.locator("html").getAttribute("dir"),"rtl");
 await p.locator("#closePrefs").click();await p.locator("#adhkarTab").click();
 assert.equal(await p.locator(".entry").count(),9);
 await p.locator(".entry").first().locator("button").first().click();
 assert.match(await p.locator(".entry").first().locator("button").first().textContent(),/1.*3/);
 await p.locator("#timesTab").click();
 await p.clock.setSystemTime(sunriseTime-60*1000);
 await p.evaluate(v=>window.pushState({...window.state,view:v}),https.view(table,sunriseTime-60000));
 assert.equal(await p.locator("#iqamaTile").isVisible(),false);
 assert.equal(await p.locator("#adhanCount").textContent(),"00:01:00");
 await p.evaluate(()=>window.pushState({...window.state,login:{available:false}}));
 assert.equal(await p.locator("#loginPanel").isVisible(),false);
 assert.equal(errors.length,0,errors.join(";"));
 console.log("Main-window checks passed, including login preference, approval/error and non-macOS visibility: ticking timers, AM/PM, Friday timetable, two test alerts, reminder settings, mosque directory and selection, Arabic RTL, adhkar and sunrise.");
}finally{await b.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
