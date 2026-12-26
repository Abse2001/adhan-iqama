"use strict";
const {contextBridge,ipcRenderer}=require("electron");
const call=(key,...values)=>ipcRenderer.invoke(key,...values);
contextBridge.exposeInMainWorld("prayers",{
 loginAtStartup:enabled=>call("login-at-startup",enabled),
 state:()=>call("state"),translations:()=>call("translations"),refresh:()=>call("sync"),settings:x=>call("settings",x),
 source:(v,z)=>call("source",v,z),directory:(k,c,m)=>call("directory",k,c,m),
 map:()=>call("map",false),nearbyMaps:()=>call("map",true),pin:x=>call("map-pin",x),
 openSource:()=>call("open-source"),openAdhkar:x=>call("adhkar-source",x),test:k=>call("test",k),
 onState:f=>ipcRenderer.on("snapshot",(_e,v)=>f(v))
});
