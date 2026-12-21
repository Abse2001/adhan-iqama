"use strict";
const path=require("node:path");

function position(anchor,area,width=360,height=410){
 const clamp=(v,min,max)=>Math.max(min,Math.min(v,Math.max(min,max)));
 return {x:Math.round(clamp(anchor.x+anchor.width/2-width/2,area.x,area.x+area.width-width)),
  y:Math.round(clamp(anchor.y+anchor.height+6,area.y,area.y+area.height-height)),width,height};
}

function createPopover({BrowserWindow,screen,tray,ipcMain,app,path:root,state,words,show,sync,platform=process.platform}){
 let window=null,ready=false,wanted=false,blurTimer=null;
 const cancelBlur=()=>{clearTimeout(blurTimer);blurTimer=null};
 const alive=()=>window&&!window.isDestroyed();
 function update(){if(alive()&&ready&&window.isVisible())window.webContents.send("popover-state",state())}
 function hide(){
  wanted=false;cancelBlur();
  if(alive()){window.hide();window.webContents.send("popover-hidden")}
 }
 function place(){
  if(!alive())return;
  const anchor=tray.getBounds();
  window.setBounds(position(anchor,screen.getDisplayMatching(anchor).workArea));
 }
 function reveal(){
  if(!wanted||!ready||!alive())return;
  place();
  // A macOS panel becomes key without activating the app or its main window.
  window.show();update();
 }
 function make(){
  window=new BrowserWindow({title:"Adhan & Iqama",width:360,height:410,show:false,frame:false,
   ...(platform==="darwin"?{type:"panel",vibrancy:"popover",visualEffectState:"active"}:{}),
   resizable:false,movable:false,minimizable:false,maximizable:false,fullscreenable:false,
   skipTaskbar:true,hiddenInMissionControl:true,acceptFirstMouse:true,backgroundColor:"#101e27",
   webPreferences:{preload:path.join(root,"popover-preload.cjs"),sandbox:true,contextIsolation:true,nodeIntegration:false,spellcheck:false}});
  if(platform==="darwin"){
   // The nonactivating panel already has all-Spaces semantics. Avoid process-type
   // transformation (which briefly hides the Dock/main window) on this panel.
   window.setVisibleOnAllWorkspaces(true,{visibleOnFullScreen:true,skipTransformProcessType:true});
   window.setAlwaysOnTop(true,"pop-up-menu");
  }
  window.webContents.setWindowOpenHandler(()=>({action:"deny"}));
  window.webContents.on("will-navigate",e=>e.preventDefault());
  window.webContents.on("before-input-event",(e,input)=>{if(input.key==="Escape"){e.preventDefault();hide()}});
  window.on("blur",()=>{
   // A tray click can blur before its click event. Let that click toggle the
   // existing visible panel closed, rather than immediately reopening it.
   cancelBlur();blurTimer=setTimeout(hide,150);
  });
  window.on("close",e=>{if(!app.isQuitting){e.preventDefault();hide()}});
  window.on("closed",()=>{cancelBlur();window=null;ready=false;wanted=false});
  window.once("ready-to-show",()=>{ready=true;reveal()});
  window.loadFile(path.join(root,"popover.html"));
 }
 function toggle(){
  cancelBlur();
  if(wanted||(alive()&&window.isVisible())){hide();return}
  wanted=true;
  if(!alive())make();
  reveal();
 }
 function handle(name,fn){
  ipcMain.handle(name,(event,...args)=>{
   const frame=window?.webContents?.mainFrame;
   if(!alive()||!frame||event.sender!==window.webContents||event.senderFrame?.routingId!==frame.routingId||event.senderFrame?.processId!==frame.processId)throw Error("Invalid popover request");
   return fn(...args);
  });
 }
 handle("popover-state",state);handle("popover-translations",()=>words);
 handle("popover-close",hide);handle("popover-open",()=>{hide();show()});
 handle("popover-refresh",sync);handle("popover-quit",()=>app.quit());
 const displayChanged=()=>{if(alive()&&window.isVisible())place()};
 for(const event of ["display-added","display-removed","display-metrics-changed"])screen.on(event,displayChanged);
 app.on("before-quit",()=>{cancelBlur();for(const event of ["display-added","display-removed","display-metrics-changed"])screen.removeListener(event,displayChanged)});
 return {toggle,hide,update};
}
module.exports={createPopover,position};
