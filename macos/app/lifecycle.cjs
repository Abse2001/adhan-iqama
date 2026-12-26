"use strict";

// A main-window lifecycle independent of the status-item panel and scheduler.
// LSUIElement in the packaged Info.plist keeps startup in accessory mode.
function createLifecycle({app,makeWindow,getWindow,beforeShow=()=>{},platform=process.platform}){
 const mac=platform==="darwin",readyWindows=new WeakSet();
 let started=false,wanted=false,epoch=0,dockTask=null,acceptActivation=false;
 const alive=w=>w&&!w.isDestroyed();
 // Electron documents that repeated dock.hide calls within one second can be
 // ignored. Accessory policy is the immediate native no-Dock state, including
 // rapid startup/close/reopen/close transitions.
 const hideDock=()=>{if(mac){app.dock?.hide();app.setActivationPolicy("accessory")}};
 function hide(){
  wanted=false;const version=++epoch;const w=getWindow();if(alive(w))w.hide();hideDock();
  // Cocoa can finish a close/activation transition after the close listener.
  setImmediate(()=>{if(!wanted&&epoch===version&&!app.isQuitting)hideDock()});
 }
 function reveal(){
  const w=getWindow();
  if(!started||!wanted||app.isQuitting||!alive(w)||!readyWindows.has(w)||dockTask)return;
  const version=epoch;
  const finish=()=>{
   if(!wanted||app.isQuitting||version!==epoch||!alive(w)){if(!wanted)hideDock();return}
   if(w.isMinimized())w.restore();
   w.show();w.focus();
  };
  if(mac&&app.dock){
   // Wait for Electron's activation-policy transition before focusing the window.
   dockTask=Promise.resolve().then(()=>{app.setActivationPolicy("regular");return app.dock.show()}).catch(()=>{}).then(finish).finally(()=>{
    dockTask=null;
    if(wanted&&version!==epoch&&!app.isQuitting)reveal();
   });
  }else finish();
 }
 function show(){
  if(app.isQuitting)return;
  beforeShow();wanted=true;
  if(!started)return;
  if(!alive(getWindow()))makeWindow();
  reveal();
 }
 function attach(w){
  w.on("close",e=>{if(!app.isQuitting){e.preventDefault();hide()}});
  w.on("hide",()=>{if(wanted&&!app.isQuitting){wanted=false;epoch++;hideDock()}});
  w.on("closed",()=>{if(!app.isQuitting&&getWindow()===w)hide()});
  w.once("ready-to-show",()=>{readyWindows.add(w);reveal()});
 }
 function start({background=false}={}){
  if(started)return;
  started=true;hideDock();
  // Login startup can emit an initial activate event. Only later activation
  // (Finder/Dock reopening) is a foreground request; explicit requests queue.
  setImmediate(()=>{acceptActivation=true});
  if(wanted||!background)show();
 }
 app.on("activate",()=>{if(acceptActivation)show()});
 app.on("second-instance",(_e,argv=[])=>{if(!mac||!argv.includes("--background"))show()});
 app.on("before-quit",()=>{wanted=false;epoch++});
 if(mac)app.on("window-all-closed",hideDock);
 return {attach,start,show,hide};
}
module.exports={createLifecycle};
