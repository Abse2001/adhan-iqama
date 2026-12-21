"use strict";
const {contextBridge,ipcRenderer}=require("electron");
const call=key=>ipcRenderer.invoke("popover-"+key);
contextBridge.exposeInMainWorld("popover",{
 state:()=>call("state"),translations:()=>call("translations"),close:()=>call("close"),
 open:()=>call("open"),refresh:()=>call("refresh"),quit:()=>call("quit"),
 onState:f=>ipcRenderer.on("popover-state",(_e,v)=>f(v)),
 onHidden:f=>ipcRenderer.on("popover-hidden",()=>f())
});
