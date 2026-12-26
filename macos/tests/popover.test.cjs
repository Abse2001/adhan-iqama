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
async function boot(options={}){
 let resolveFetch;
 let now=timing.timetable(table,"2026-12-11").adhan[0].at-16*60000;
 const activationCalls=[],dockCalls=[],loginCalls=[],writes=[],dockResolvers=[];let dockVisible=false,quitCalls=0;
 const windows=[],handlers=new Map(),intervals=[],timeouts=new Map(),notifications=[];
 const app=new EventEmitter();Object.assign(app,{setName(){},setPath(){},getPath:()=>"/mock",getLocale:()=>"en",isPackaged:options.packaged!==false,requestSingleInstanceLock:()=>options.lock!==false,whenReady:()=>Promise.resolve(),
  setActivationPolicy:policy=>{activationCalls.push(policy);dockVisible=policy==="regular"},
  dock:{hide(){if(!options.ignoredDockHide)dockVisible=false;dockCalls.push("hide")},show(){dockCalls.push("show");if(options.deferDock)return new Promise(resolve=>dockResolvers.push(()=>{dockVisible=true;resolve()}));dockVisible=true;return Promise.resolve()},isVisible:()=>dockVisible},
  getLoginItemSettings:()=>({openAtLogin:false,status:"not-registered",wasOpenedAtLogin:options.loginLaunch===true,...options.loginState}),
  setLoginItemSettings:v=>{loginCalls.push(v);if(options.loginFails)throw Error("login unavailable");options.loginState={...options.loginState,openAtLogin:v.openAtLogin,status:options.approval?"requires-approval":v.openAtLogin?"enabled":"not-registered"}},
  quit(){quitCalls++;this.emit("before-quit")}});
 class Window extends EventEmitter{
  constructor(options){super();Object.assign(this,{options,visible:false,destroyed:false,calls:[],webContents:new EventEmitter()});Object.assign(this.webContents,{mainFrame:{routingId:1,processId:1},send:(...args)=>this.calls.push(["send",...args]),setWindowOpenHandler:f=>this.openHandler=f});windows.push(this)}
  isMinimized(){return this.minimized===true}restore(){this.minimized=false;this.calls.push(["restore"])}
  isDestroyed(){return this.destroyed}isVisible(){return this.visible}
  show(){this.visible=true;this.calls.push(["show"])}hide(){this.visible=false;this.calls.push(["hide"]);this.emit("hide")}focus(){this.calls.push(["focus"])}
  loadFile(file){this.file=file}setBounds(b){this.bounds=b}setVisibleOnAllWorkspaces(...args){this.spaces=args}setAlwaysOnTop(...args){this.level=args}
 }
 let tray;
 class Tray extends EventEmitter{constructor(){super();tray=this;this.anchor={x:1900,y:0,width:20,height:24}}getBounds(){return this.anchor}setToolTip(){}setIgnoreDoubleClickEvents(){}popUpContextMenu(m){this.menu=m}}
 class Notification extends EventEmitter{static isSupported(){return true}constructor(options){super();notifications.push(options)}show(){}}
 const screen=new EventEmitter();screen.area={x:0,y:24,width:1920,height:1056};screen.getDisplayMatching=anchor=>{screen.anchor=anchor;return {workArea:screen.area}};
 const electron={app,BrowserWindow:Window,Tray,Menu:{buildFromTemplate:x=>x},Notification,nativeImage:{createFromPath:()=>({})},ipcMain:{handle:(k,f)=>handlers.set(k,f)},shell:{openExternal(){}},powerMonitor:new EventEmitter(),session:{defaultSession:{setPermissionRequestHandler(){},setPermissionCheckHandler(){}}},screen};
 const fileSystem={readFileSync:f=>JSON.stringify(f.endsWith("settings.json")?{id:table.id,zone:table.zone,voice:false,language:"en",launchAtLogin:options.savedLogin===true,adhan:{lead:15,enabled:true},iqama:{lead:15,enabled:true}}:{id:table.id,zone:table.zone,at:now,data:feed}),mkdirSync(){},writeFileSync:(_f,data)=>writes.push(JSON.parse(data)),renameSync(){},unlinkSync(){}};
 const setTimeout=f=>{const id={unref(){return this}};timeouts.set(id,f);return id},clearTimeout=id=>timeouts.delete(id);
 const context={console,Buffer,URL,AbortSignal,Intl,process:{platform:options.platform??"darwin",argv:options.argv??[]},__dirname:path.resolve(__dirname,"../app"),Date:class extends Date{static now(){return now}},setImmediate,setInterval:(f,ms)=>intervals.push({f,ms}),setTimeout,clearTimeout,fetch:()=>new Promise(resolve=>{resolveFetch=resolve}),require:name=>name==="electron"?electron:name==="node:fs"?fileSystem:name==="./popover.cjs"?{createPopover:opts=>{
   const module={exports:{}};vm.runInNewContext(fs.readFileSync(path.join(__dirname,"../app/popover.cjs"),"utf8"),{module,require,setTimeout,clearTimeout,process:{platform:"darwin"}});return module.exports.createPopover(opts);
  }}:name==="./lifecycle.cjs"?require("../app/lifecycle.cjs"):name==="./timing.cjs"?timing:name==="./translations.json"?words:require(name)};
 vm.runInNewContext(fs.readFileSync(path.join(__dirname,"../app/main.cjs"),"utf8"),context);await new Promise(resolve=>setImmediate(resolve));
 if(!options.manualReady)windows.find(w=>w.options.frame!==false)?.emit("ready-to-show");
 await new Promise(resolve=>setImmediate(resolve));
 return {activationCalls,dockCalls,loginCalls,writes,dockResolvers,get quitCalls(){return quitCalls},settle:()=>new Promise(resolve=>setImmediate(resolve)),get main(){return windows.find(w=>w.options.frame!==false&&!w.destroyed)},respond:async data=>{resolveFetch(new Response(JSON.stringify(data)));await new Promise(resolve=>setImmediate(resolve))},windows,get tray(){return tray},app,screen,intervals,timeouts,notifications,invoke:(name,w,...args)=>handlers.get(name)({sender:w.webContents,senderFrame:w.webContents.mainFrame},...args),advance:ms=>{now+=ms},clock:()=>intervals.find(x=>x.ms===1000).f()};
}

test("tray entry point opens one full-screen panel, toggles, dismisses, preserves main/menu and isolates IPC",async()=>{
 const h=await boot(),main=h.windows[0],initialForegroundCalls=main.calls.filter(c=>["show","focus"].includes(c[0])).length;h.tray.emit("click");const panel=h.windows[1];
 assert.equal(panel.options.type,"panel");assert.equal(panel.options.parent,undefined);assert.equal(panel.options.show,false);assert.equal(panel.options.fullscreenable,false);
 assert.deepEqual(JSON.parse(JSON.stringify(panel.spaces)),[true,{visibleOnFullScreen:true,skipTransformProcessType:true}]);assert.deepEqual(JSON.parse(JSON.stringify(panel.level)),[true,"pop-up-menu"]);
 assert.equal(panel.options.webPreferences.sandbox,true);
 h.tray.emit("click");panel.emit("ready-to-show");assert.equal(panel.visible,false,"cancel during load");h.tray.emit("click");assert.equal(panel.visible,true);assert.equal(main.calls.filter(c=>["show","focus"].includes(c[0])).length,initialForegroundCalls,"tray must not show/focus main app");
 assert.equal(panel.bounds.x,1560);assert.equal(h.screen.anchor,h.tray.anchor);h.clock();assert.ok(panel.calls.filter(c=>c[1]==="popover-state").at(-1)[2].countdowns.nextIqama);
 panel.emit("blur");h.tray.emit("click");assert.equal(panel.visible,false,"blur before tray click stays closed");
 const count=panel.calls.filter(c=>c[1]==="popover-state").length;h.clock();assert.equal(panel.calls.filter(c=>c[1]==="popover-state").length,count);
 h.tray.anchor={x:-1850,y:0,width:20,height:24};h.screen.area={x:-1920,y:24,width:1920,height:1056};h.tray.emit("click");assert.equal(h.windows.length,2);assert.equal(panel.bounds.x,-1920);
 h.screen.emit("display-metrics-changed");assert.ok(panel.bounds.x<0);panel.emit("blur");for(const f of [...h.timeouts.values()])f();assert.equal(panel.visible,false);
 h.tray.emit("click");let prevented=false;panel.webContents.emit("before-input-event",{preventDefault(){prevented=true}},{key:"Escape"});assert.equal(prevented,true);assert.equal(panel.visible,false);
 h.tray.emit("right-click");assert.equal(h.tray.menu.length,4);assert.match(h.tray.menu[0].label,/Open/);
 h.tray.emit("click");h.invoke("popover-open",panel);await h.settle();assert.equal(panel.visible,false);assert.ok(main.calls.some(c=>c[0]==="focus"));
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

test("red close hides Dock while popover, clock and both reminders remain alive; reopening uses one main window",async()=>{
 const h=await boot(),main=h.main;assert.equal(main.visible,true);assert.equal(h.app.dock.isVisible(),true);
 let prevented=false;main.emit("close",{preventDefault(){prevented=true}});
 assert.equal(prevented,true);assert.equal(main.visible,false);assert.equal(h.app.dock.isVisible(),false);assert.equal(h.quitCalls,0);
 h.tray.emit("click");const panel=h.windows.find(w=>w.options.frame===false);panel.emit("ready-to-show");
 assert.equal(panel.visible,true);assert.equal(h.app.dock.isVisible(),false);
 h.advance(60000);h.clock();assert.equal(h.notifications.length,1);h.advance(30*60000);h.clock();assert.equal(h.notifications.length,2);
 assert.ok(panel.calls.filter(c=>c[1]==="popover-state").at(-1)[2].countdowns.nextIqama);
 h.invoke("popover-open",panel);await h.settle();assert.equal(main.visible,true);assert.equal(h.app.dock.isVisible(),true);assert.equal(panel.visible,false);
 main.minimized=true;h.app.emit("activate");await h.settle();assert.equal(main.minimized,false);
 assert.equal(h.windows.filter(w=>w.options.frame!==false).length,1);assert.equal(h.intervals.length,2);
 h.invoke("popover-quit",panel);assert.equal(h.quitCalls,1);assert.equal(h.app.isQuitting,true);
 prevented=false;main.emit("close",{preventDefault(){prevented=true}});assert.equal(prevented,false);
});

test("login/background startup creates no main window or Dock; Finder and manual reopening still work",async()=>{
 for(const options of [{loginLaunch:true,savedLogin:true},{argv:["--background"]}]){
  const h=await boot(options);assert.equal(h.windows.length,0);assert.equal(h.app.dock.isVisible(),false);assert.equal(h.loginCalls.length,0);
  h.app.emit("second-instance",{},["--background"]);assert.equal(h.windows.length,0);
  h.app.emit("activate");const main=h.main;assert.ok(main);main.emit("ready-to-show");await h.settle();assert.equal(main.visible,true);assert.equal(h.app.dock.isVisible(),true);
  main.emit("close",{preventDefault(){}});h.app.emit("second-instance",{},[]);await h.settle();assert.equal(main.visible,true);assert.equal(h.windows.length,1);
 }
});

test("single-instance lock, pending Dock transitions and close-before-ready do not resurrect or duplicate windows",async()=>{
 const secondary=await boot({lock:false});assert.equal(secondary.quitCalls,1);assert.equal(secondary.windows.length,0);assert.equal(secondary.intervals.length,0);
 const h=await boot({deferDock:true}),main=h.main;assert.equal(main.visible,false);
 main.emit("close",{preventDefault(){}});h.dockResolvers.shift()();await h.settle();assert.equal(main.visible,false);assert.equal(h.app.dock.isVisible(),false);
 h.app.emit("activate");h.app.emit("activate");await h.settle();assert.equal(h.windows.length,1);h.dockResolvers.shift()();await h.settle();assert.equal(main.visible,true);
 main.emit("close",{preventDefault(){}});main.destroyed=true;main.emit("closed");h.app.emit("activate");
 const replacement=h.main;assert.notEqual(replacement,main);replacement.emit("close",{preventDefault(){}});replacement.emit("ready-to-show");await h.settle();assert.equal(replacement.visible,false);
});

test("login preference persists, reports macOS approval/errors, and never registers on startup",async()=>{
 const h=await boot({approval:true});assert.equal(h.loginCalls.length,0);
 assert.equal(h.invoke("login-at-startup",h.main,true),true);assert.equal(h.writes.at(-1).launchAtLogin,true);
 assert.deepEqual(JSON.parse(JSON.stringify(h.loginCalls[0])),{type:"mainAppService",openAtLogin:true});
 let s=h.invoke("state",h.main);assert.equal(s.login.requested,true);assert.equal(s.login.status,"requires-approval");
 assert.equal(h.invoke("login-at-startup",h.main,false),true);assert.equal(h.writes.at(-1).launchAtLogin,false);
 assert.equal(h.invoke("login-at-startup",h.main,"true"),false);
 const failed=await boot({loginFails:true});assert.equal(failed.invoke("login-at-startup",failed.main,true),false);assert.equal(failed.invoke("state",failed.main).login.status,"error");
 const dev=await boot({packaged:false});assert.equal(dev.invoke("login-at-startup",dev.main,true),false);assert.equal(dev.loginCalls.length,0);
 const restored=await boot({savedLogin:true,loginState:{openAtLogin:false,status:"not-registered"}});assert.equal(restored.invoke("state",restored.main).login.requested,true);assert.equal(restored.loginCalls.length,0,"respect changes made in System Settings");
});

test("non-macOS behavior never calls macOS Dock or login APIs",async()=>{
 const h=await boot({platform:"linux",loginLaunch:true,argv:["--background"]});assert.equal(h.main.visible,true);assert.equal(h.dockCalls.length,0);
 assert.equal(h.invoke("state",h.main).login.available,false);assert.equal(h.invoke("login-at-startup",h.main,true),false);
 h.main.emit("close",{preventDefault(){}});assert.equal(h.main.visible,false);assert.equal(h.dockCalls.length,0);assert.equal(h.loginCalls.length,0);assert.equal(h.activationCalls.length,0);
});

test("background status-item Open creates one main window and an explicit manual launch before ready queues once",async()=>{
 const h=await boot({loginLaunch:true});h.tray.emit("click");const panel=h.windows[0];panel.emit("ready-to-show");assert.equal(h.app.dock.isVisible(),false);
 h.invoke("popover-open",panel);const main=h.main;assert.ok(main);assert.equal(main.visible,false);main.emit("ready-to-show");await h.settle();assert.equal(main.visible,true);assert.equal(h.app.dock.isVisible(),true);assert.equal(panel.visible,false);
 const early=await boot({manualReady:true});early.app.emit("second-instance",{},[]);early.app.emit("second-instance",{},[]);assert.equal(early.windows.length,1);early.main.emit("ready-to-show");await early.settle();assert.equal(early.main.visible,true);
});


test("accessory policy hides the Dock even when Electron ignores rapid repeated hide calls",async()=>{
 const h=await boot({ignoredDockHide:true});assert.equal(h.app.dock.isVisible(),true);
 for(let i=0;i<3;i++){
  h.main.emit("close",{preventDefault(){}});await h.settle();assert.equal(h.app.dock.isVisible(),false);assert.equal(h.activationCalls.at(-1),"accessory");
  h.app.emit("activate");await h.settle();assert.equal(h.app.dock.isVisible(),true);
 }
});
