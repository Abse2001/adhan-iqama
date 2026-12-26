"use strict";
// Drive the real packaged app's main process via its localhost Node inspector.
// No browser UI, user Mac, OS login registration, or Gatekeeper changes.
const assert=require("node:assert/strict"),{spawn,spawnSync}=require("node:child_process"),fs=require("node:fs"),path=require("node:path");
const bundle=process.argv[2];
if(process.platform!=="darwin"||!bundle)throw Error("Run on a cloud macOS runner with a packaged .app path");
const executable=path.join(bundle,"Contents/MacOS/Adhan & Iqama");
assert.equal(spawnSync("/usr/libexec/PlistBuddy",["-c","Print :LSUIElement",path.join(bundle,"Contents/Info.plist")],{encoding:"utf8"}).stdout.trim(),"true");
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const observed=[],children=new Set();
const record=entry=>{observed.push(entry);console.log(JSON.stringify(entry))};
const trackedSpawn=(...args)=>{const c=spawn(...args);children.add(c);c.once("exit",()=>children.delete(c));return c};
setTimeout(()=>{for(const c of children)c.kill("SIGKILL");console.error("Native lifecycle smoke deadline exceeded");process.exit(1)},120000).unref();
const electron="process.getBuiltinModule('module').createRequire(process.execPath)('electron')";
async function launch(args){
 const child=trackedSpawn(executable,["--inspect=127.0.0.1:0",...args],{stdio:["ignore","pipe","pipe"]});
 let stderr="",exit;child.stderr.on("data",b=>{stderr+=b});child.on("exit",(code,signal)=>{exit={code,signal}});
 let match;for(let i=0;i<200;i++){match=/Debugger listening on (ws:\/\/127\.0\.0\.1:\d+\/[^\s]+)/.exec(stderr);if(match)break;if(exit)throw Error(stderr);await delay(50)}
 assert.ok(match,"Node inspector did not start: "+stderr);
 const socket=new WebSocket(match[1]),pending=new Map();let id=0;
 await new Promise((resolve,reject)=>{socket.addEventListener("open",resolve,{once:true});socket.addEventListener("error",reject,{once:true})});
 socket.addEventListener("message",event=>{const r=JSON.parse(event.data);if(r.id&&pending.has(r.id)){const {resolve,reject}=pending.get(r.id);pending.delete(r.id);r.error?reject(Error(r.error.message)):resolve(r.result)}});
 socket.addEventListener("close",()=>{for(const p of pending.values())p.reject(Error("Inspector closed"));pending.clear()});
 async function evaluate(expression){
  const next=++id,result=new Promise((resolve,reject)=>pending.set(next,{resolve,reject}));
  socket.send(JSON.stringify({id:next,method:"Runtime.evaluate",params:{expression,returnByValue:true,awaitPromise:true}}));
  const r=await result;if(r.exceptionDetails)throw Error(JSON.stringify(r.exceptionDetails));return r.result.value;
 }
 const evalApp=body=>evaluate(`(()=>{const e=${electron};${body}})()`);
 const state=async()=>{
  try{return await evalApp("if(!e.app?.isReady())return {ready:false,dock:false,windows:[]};return {ready:true,dock:e.app.dock.isVisible(),windows:e.BrowserWindow.getAllWindows().map(w=>({id:w.id,visible:w.isVisible(),minimized:w.isMinimized()})),login:e.app.isReady()?e.app.getLoginItemSettings({type:'mainAppService'}).status:null}")}
  catch(error){
   // The inspector can accept connections before Electron installs its native
   // module loader. Poll readiness, rather than failing a fresh second launch.
   if(error.message.includes("Cannot find module 'electron'"))return {ready:false,dock:false,windows:[]};
   throw error;
  }
 };
 async function until(check,label){let s;for(let i=0;i<200;i++){if(exit)throw Error("Unexpected app exit: "+stderr);s=await state();if(check(s))return s;await delay(50)}throw Error(label+": "+JSON.stringify(s)+" trace="+JSON.stringify(await evalApp("return globalThis.__lifecycleTrace"))+"\n"+stderr)}
 async function quit(){
  if(!exit){await evalApp("setImmediate(()=>e.app.quit());return true").catch(()=>{});socket.close();for(let i=0;i<200&&!exit;i++)await delay(50)}
  assert.ok(exit,"Quit did not terminate app");assert.equal(exit.code,0,stderr);
 }
 const forceCleanup=()=>{socket.close();if(!exit)child.kill("SIGTERM")};
 return {child,state,until,evalApp,quit,forceCleanup};
}
(async()=>{
 let app;
 try{
  app=await launch([]);
  let s=await app.until(s=>s.ready&&s.dock&&s.windows.length===1&&s.windows[0].visible,"manual startup");const original=s.windows[0].id;
  await app.evalApp("globalThis.__lifecycleTrace=[];e.app.on('activate',()=>globalThis.__lifecycleTrace.push({event:'activate',dock:e.app.dock.isVisible()}));return true");
  record({flow:"manual launch",state:s});
  await app.evalApp("e.BrowserWindow.getAllWindows()[0].close();return true");
  s=await app.until(s=>!s.dock&&s.windows.length===1&&!s.windows[0].visible,"red close");record({flow:"red close leaves app alive without Dock",state:s});
  await app.evalApp("e.app.emit('activate');return true");s=await app.until(s=>s.dock&&s.windows[0]?.visible,"Finder reopen");assert.equal(s.windows[0].id,original);
  await app.evalApp("e.BrowserWindow.getAllWindows()[0].minimize();e.app.emit('activate');return true");await app.until(s=>s.windows[0]?.visible&&!s.windows[0].minimized,"restore minimized");
  await app.quit();record({flow:"explicit Quit terminates",passed:true});
  app=await launch(["--background"]);s=await app.until(s=>s.ready&&!s.dock&&s.windows.length===0,"background startup");await delay(1000);s=await app.state();assert.equal(s.windows.length,0);assert.equal(s.dock,false);record({flow:"background startup (simulates login path)",state:s});
  const secondary=trackedSpawn(executable,["--background"],{stdio:"ignore"});await new Promise((resolve,reject)=>{const timer=setTimeout(()=>reject(Error("secondary instance did not exit")),15000);secondary.on("exit",code=>{clearTimeout(timer);try{assert.equal(code,0);resolve()}catch(e){reject(e)}})});
  s=await app.state();assert.equal(s.windows.length,0);assert.equal(s.dock,false);record({flow:"duplicate background launch exits without opening main window",passed:true});
  await app.evalApp("e.app.emit('activate');return true");s=await app.until(s=>s.dock&&s.windows.length===1&&s.windows[0].visible,"open main after background");record({flow:"main opens after background launch",state:s});
  await app.quit();
  const report={platform:process.platform,arch:process.arch,bundle,observed,actualOSLoginOrRestartTested:false,physicalFullScreenDisplaysTested:false,realNotificationDeliveryTested:false};
  if(process.env.NATIVE_REPORT)fs.writeFileSync(process.env.NATIVE_REPORT,JSON.stringify(report,null,2)+"\n");console.log(JSON.stringify(report,null,2));
 }finally{app?.forceCleanup()}
})().catch(e=>{console.error(e);process.exitCode=1});
