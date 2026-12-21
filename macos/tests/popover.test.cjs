"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),vm=require("node:vm"),fs=require("node:fs"),path=require("node:path");
const {EventEmitter}=require("node:events");
const timing=require("../app/timing.cjs"),words=require("../app/translations.json"),feed=require("./timetable-fixture.json");
const {position}=require("../app/popover.cjs"),table=timing.parse(feed,timing.DEFAULT_ID,timing.DEFAULT_ZONE);

test("both prayer countdowns retain Fajr offset, Friday labels, sunrise independence and rollover",()=>{
 const d=timing.timetable(table,"2026-12-11"),f=d.adhan[0];
 let next=timing.nextPrayers(table,f.at-1000);
 assert.equal(next.nextAdhan.label,"fajr");assert.equal(next.nextIqama.at-f.at,30*60000);
 next=timing.nextPrayers(table,f.at);assert.equal(next.nextAdhan.label,"dhuhr");assert.equal(next.nextIqama.label,"fajr");
 next=timing.nextPrayers(table,d.iqama[0].at);assert.equal(timing.view(table,d.iqama[0].at).mode,"sunrise");
 assert.equal(next.nextAdhan.label,"dhuhr");assert.equal(next.nextIqama.label,"jumuah");
 assert.equal(timing.nextPrayers(table,d.iqama.at(-1).at).nextAdhan.date,"2026-12-12");
 assert.deepEqual(timing.nextPrayers({...table,days:new Map()},f.at),{nextAdhan:null,nextIqama:null});
});
test("placement clamps at edges and supports negative display coordinates",()=>{
 assert.deepEqual(position({x:1900,y:0,width:20,height:24},{x:0,y:24,width:1920,height:1056}),{x:1560,y:30,width:360,height:410});
 assert.deepEqual(position({x:-1900,y:-1080,width:22,height:24},{x:-1920,y:-1056,width:1920,height:1056}),{x:-1920,y:-1050,width:360,height:410});
});
// Execute the real main.cjs entry point with Electron/OS doubles. These assertions
// cover tray wiring/API intent, not physical macOS WindowServer/Space behavior.
async function boot(){
 let resolveFetch;
 let now=timing.timetable(table,"2026-12-11").adhan[0].at-16*60000;
 const windows=[],handlers=new Map(),intervals=[],timeouts=new Map(),notifications=[];
 const app=new EventEmitter();Object.assign(app,{setName(){},setPath(){},getPath:()=>"/mock",getLocale:()=>"en",requestSingleInstanceLock:()=>true,whenReady:()=>Promise.resolve(),quit(){this.emit("before-quit")}});
 class Window extends EventEmitter{
  constructor(options){super();Object.assign(this,{options,visible:false,destroyed:false,calls:[],webContents:new EventEmitter()});Object.assign(this.webContents,{mainFrame:{routingId:1,processId:1},send:(...args)=>this.calls.push(["send",...args]),setWindowOpenHandler:f=>this.openHandler=f});windows.push(this)}
  isDestroyed(){return this.destroyed}isVisible(){return this.visible}
  show(){this.visible=true;this.calls.push(["show"])}hide(){this.visible=false;this.calls.push(["hide"])}focus(){this.calls.push(["focus"])}
  loadFile(file){this.file=file}setBounds(b){this.bounds=b}setVisibleOnAllWorkspaces(...args){this.spaces=args}setAlwaysOnTop(...args){this.level=args}
 }
 let tray;
 class Tray extends EventEmitter{constructor(){super();tray=this;this.anchor={x:1900,y:0,width:20,height:24}}getBounds(){return this.anchor}setToolTip(){}setIgnoreDoubleClickEvents(){}popUpContextMenu(m){this.menu=m}}
 class Notification extends EventEmitter{static isSupported(){return true}constructor(options){super();notifications.push(options)}show(){}}
 const screen=new EventEmitter();screen.area={x:0,y:24,width:1920,height:1056};screen.getDisplayMatching=anchor=>{screen.anchor=anchor;return {workArea:screen.area}};
 const electron={app,BrowserWindow:Window,Tray,Menu:{buildFromTemplate:x=>x},Notification,nativeImage:{createFromPath:()=>({})},ipcMain:{handle:(k,f)=>handlers.set(k,f)},shell:{openExternal(){}},powerMonitor:new EventEmitter(),session:{defaultSession:{setPermissionRequestHandler(){},setPermissionCheckHandler(){}}},screen};
 const fileSystem={readFileSync:f=>JSON.stringify(f.endsWith("settings.json")?{id:table.id,zone:table.zone,voice:false,language:"en",adhan:{lead:15,enabled:true},iqama:{lead:15,enabled:true}}:{id:table.id,zone:table.zone,at:now,data:feed}),mkdirSync(){},writeFileSync(){},renameSync(){},unlinkSync(){}};
 const setTimeout=f=>{const id={unref(){return this}};timeouts.set(id,f);return id},clearTimeout=id=>timeouts.delete(id);
 const context={console,Buffer,URL,AbortSignal,Intl,process:{platform:"darwin"},__dirname:path.resolve(__dirname,"../app"),Date:class extends Date{static now(){return now}},setInterval:(f,ms)=>intervals.push({f,ms}),setTimeout,clearTimeout,fetch:()=>new Promise(resolve=>{resolveFetch=resolve}),require:name=>name==="electron"?electron:name==="node:fs"?fileSystem:name==="./popover.cjs"?{createPopover:opts=>{
   const module={exports:{}};vm.runInNewContext(fs.readFileSync(path.join(__dirname,"../app/popover.cjs"),"utf8"),{module,require,setTimeout,clearTimeout,process:{platform:"darwin"}});return module.exports.createPopover(opts);
  }}:name==="./timing.cjs"?timing:name==="./translations.json"?words:require(name)};
 vm.runInNewContext(fs.readFileSync(path.join(__dirname,"../app/main.cjs"),"utf8"),context);await new Promise(resolve=>setImmediate(resolve));
 return {respond:async data=>{resolveFetch(new Response(JSON.stringify(data)));await new Promise(resolve=>setImmediate(resolve))},windows,get tray(){return tray},app,screen,intervals,timeouts,notifications,invoke:(name,w,...args)=>handlers.get(name)({sender:w.webContents,senderFrame:w.webContents.mainFrame},...args),advance:ms=>{now+=ms},clock:()=>intervals.find(x=>x.ms===1000).f()};
}

test("tray entry point opens one full-screen panel, toggles, dismisses, preserves main/menu and isolates IPC",async()=>{
 const h=await boot(),main=h.windows[0];h.tray.emit("click");const panel=h.windows[1];
 assert.equal(panel.options.type,"panel");assert.equal(panel.options.parent,undefined);assert.equal(panel.options.show,false);assert.equal(panel.options.fullscreenable,false);
 assert.deepEqual(JSON.parse(JSON.stringify(panel.spaces)),[true,{visibleOnFullScreen:true,skipTransformProcessType:true}]);assert.deepEqual(JSON.parse(JSON.stringify(panel.level)),[true,"pop-up-menu"]);
 assert.equal(panel.options.webPreferences.sandbox,true);
 h.tray.emit("click");panel.emit("ready-to-show");assert.equal(panel.visible,false,"cancel during load");h.tray.emit("click");assert.equal(panel.visible,true);assert.equal(main.calls.filter(c=>["show","focus"].includes(c[0])).length,0,"tray must not show/focus main app");
 assert.equal(panel.bounds.x,1560);assert.equal(h.screen.anchor,h.tray.anchor);h.clock();assert.ok(panel.calls.filter(c=>c[1]==="popover-state").at(-1)[2].countdowns.nextIqama);
 panel.emit("blur");h.tray.emit("click");assert.equal(panel.visible,false,"blur before tray click stays closed");
 const count=panel.calls.filter(c=>c[1]==="popover-state").length;h.clock();assert.equal(panel.calls.filter(c=>c[1]==="popover-state").length,count);
 h.tray.anchor={x:-1850,y:0,width:20,height:24};h.screen.area={x:-1920,y:24,width:1920,height:1056};h.tray.emit("click");assert.equal(h.windows.length,2);assert.equal(panel.bounds.x,-1920);
 h.screen.emit("display-metrics-changed");assert.ok(panel.bounds.x<0);panel.emit("blur");for(const f of [...h.timeouts.values()])f();assert.equal(panel.visible,false);
 h.tray.emit("click");let prevented=false;panel.webContents.emit("before-input-event",{preventDefault(){prevented=true}},{key:"Escape"});assert.equal(prevented,true);assert.equal(panel.visible,false);
 h.tray.emit("right-click");assert.equal(h.tray.menu.length,4);assert.match(h.tray.menu[0].label,/Open/);
 h.tray.emit("click");h.invoke("popover-open",panel);assert.equal(panel.visible,false);assert.ok(main.calls.some(c=>c[0]==="focus"));
 assert.throws(()=>h.invoke("popover-open",main),/Invalid popover request/);assert.throws(()=>h.invoke("state",panel),/Invalid request/);
 h.tray.emit("click");panel.emit("close",{preventDefault(){}});assert.equal(panel.visible,false);
 h.tray.emit("click");panel.destroyed=true;panel.emit("closed");h.tray.emit("click");assert.equal(h.windows.length,3);assert.equal(h.intervals.filter(i=>i.ms===1000).length,1);
});

test("entry point updates both countdowns/settings, expires tables, keeps independent 15-minute reminders",async()=>{
 const h=await boot();h.tray.emit("click");const panel=h.windows[1];panel.emit("ready-to-show");const state=()=>h.invoke("popover-state",panel);
 const before=state();h.advance(1000);h.clock();assert.equal(state().now-before.now,1000);assert.equal(state().countdowns.nextIqama.at-before.countdowns.nextIqama.at,0);
 h.invoke("settings",h.windows[0],{language:"ar",voice:false,adhan:{enabled:true,lead:15},iqama:{enabled:true,lead:15}});assert.equal(panel.calls.filter(c=>c[1]==="popover-state").at(-1)[2].language,"ar");
 h.advance(59000);h.clock();assert.equal(h.notifications.length,1);h.clock();assert.equal(h.notifications.length,1,"deduplicates");h.advance(30*60000);h.clock();assert.equal(h.notifications.length,2,"iqama reminder");
 assert.ok(h.notifications.every(n=>!n.body.includes("00:")),"no countdown notification");h.advance(8*86400000);h.clock();assert.equal(state().countdowns,null);assert.equal(state().status,"noData");
});


test("refresh and source/timezone changes publish new countdowns immediately",async()=>{
 const h=await boot();h.tray.emit("click");const panel=h.windows[1];panel.emit("ready-to-show");
 const state=()=>h.invoke("popover-state",panel),before=state();
 const modified=structuredClone(feed),row=modified.model.salahTimings.find(r=>r.month===12&&r.day===11);
 row.fajr[0].salahTime="06:45";
 await h.respond(modified);
 assert.notEqual(state().countdowns.nextAdhan.at,before.countdowns.nextAdhan.at);
 assert.equal(panel.calls.filter(c=>c[1]==="popover-state").at(-1)[2].status,"live");
 const source=h.invoke("source",h.windows[0],table.id,"America/New_York");await h.respond(feed);assert.equal(await source,true);
 assert.equal(state().settings.zone,"America/New_York");
 assert.equal(panel.calls.filter(c=>c[1]==="popover-state").at(-1)[2].settings.zone,"America/New_York");
});
