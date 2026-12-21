"use strict";
const assert=require("node:assert/strict"),path=require("node:path"),fs=require("node:fs"),{pathToFileURL}=require("node:url");
const {chromium}=require(process.env.PLAYWRIGHT_CORE||"playwright-core");
const timing=require("../app/timing.cjs"),words=require("../app/translations.json"),feed=require("./timetable-fixture.json");
const table=timing.parse(feed,timing.DEFAULT_ID,timing.DEFAULT_ZONE);
let now=timing.toEpoch("2026-12-11",300,table.zone);
const snapshot=(language="en",active=table,t=now)=>({language,now:t,status:active?"cached":"noData",settings:{zone:table.zone},mosque:{name:table.name},countdowns:active?timing.nextPrayers(active,t):null});
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM||"/usr/bin/chromium",headless:true,args:["--no-sandbox","--disable-dev-shm-usage"]});
 try{
  const p=await browser.newPage({viewport:{width:360,height:410},deviceScaleFactor:2}),errors=[];p.on("pageerror",e=>errors.push(e.message));
  await p.addInitScript(({words,state})=>{
   window.actions=[];window.popover={translations:async()=>words,state:async()=>state,onState:f=>window.push=f,onHidden:f=>window.hide=f};
   for(const key of ["open","close","refresh","quit"])window.popover[key]=async()=>window.actions.push(key);
  },{words,state:snapshot()});
  await p.goto(pathToFileURL(path.join(__dirname,"../app/popover.html")).href);
  await p.locator("#adhanPrayer").filter({hasText:"Fajr"}).waitFor();
  assert.equal(await p.locator('[role="timer"]').count(),2);assert.equal(await p.locator('[role="timer"][aria-live="off"]').count(),2);
  const counts=async()=>Promise.all([p.locator("#adhanCount").textContent(),p.locator("#iqamaCount").textContent()]);
  const before=await counts();await p.evaluate(s=>window.push(s),snapshot("en",table,now+2000));
  assert.notEqual((await counts())[0],before[0]);assert.notEqual((await counts())[1],before[1]);
  assert.match(await p.locator("#adhanTime").textContent(),/Dec.*AM/);assert.match(await p.locator("#status").textContent(),/Europe\/Tirane/);
  for(const lang of ["en","ar","sq"]){
   await p.evaluate(s=>window.push(s),snapshot(lang));assert.equal(await p.locator("html").getAttribute("dir"),lang==="ar"?"rtl":"ltr");
   assert.equal(await p.locator("#adhanHeading").textContent(),words.next_adhan[["en","ar","sq"].indexOf(lang)]);
   assert.equal(await p.evaluate(()=>document.documentElement.scrollHeight<=innerHeight),true,"no vertical clipping in "+lang);
   fs.mkdirSync("cache",{recursive:true});await p.screenshot({path:`cache/popover-${lang}.png`});
  }
  await p.evaluate(s=>window.push(s),snapshot("en",table,timing.timetable(table,"2026-12-11").iqama[0].at));
  assert.equal(await p.locator("#adhanPrayer").textContent(),"Dhuhr");assert.equal(await p.locator("#iqamaPrayer").textContent(),"Jumu’ah");
  assert.ok((await counts()).every(Boolean),"both remain present in sunrise period");
  await p.evaluate(s=>window.push(s),snapshot("en",table,timing.timetable(table,"2026-12-11").iqama.at(-1).at));
  assert.match(await p.locator("#adhanTime").textContent(),/Dec 12/);
  await p.evaluate(s=>window.push(s),snapshot("en",null));assert.match(await p.locator("#status").textContent(),/No recent timetable/);assert.deepEqual(await counts(),["",""]);
  await p.evaluate(s=>window.push(s),snapshot("en",{...table,days:new Map()}));assert.match(await p.locator("#iqamaPrayer").textContent(),/No upcoming/);
  await p.evaluate(s=>window.push(s),snapshot());await p.evaluate(()=>window.hide());assert.deepEqual(await counts(),["",""]);
  await p.evaluate(s=>window.push(s),snapshot());await p.locator("#open").click();await p.locator("#refresh").click();await p.locator("#quit").click();await p.locator("#close").click();await p.keyboard.press("Escape");
  assert.deepEqual(await p.evaluate(()=>window.actions),["open","refresh","quit","close","close"]);
  await p.locator("#close").focus();await p.keyboard.press("Tab");assert.equal(await p.evaluate(()=>document.activeElement.id),"open");
  assert.deepEqual(errors,[]);console.log("Popover renderer passed: both live countdowns, prayer-only sunrise period, Friday, rollover/local times, EN/AR/SQ, fit, accessible controls, no timetable, hide and actions.");
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
