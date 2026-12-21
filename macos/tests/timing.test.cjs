"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const x=require("../app/timing.cjs");
const feed=JSON.parse(fs.readFileSync(process.argv[2]||"tests/timetable-fixture.json","utf8"));
const table=x.parse(feed,x.DEFAULT_ID,x.DEFAULT_ZONE);
const fmt=e=>e&&new Intl.DateTimeFormat("en-GB",{timeZone:x.DEFAULT_ZONE,hour:"2-digit",minute:"2-digit",hourCycle:"h23"}).format(e.at);
test("validates mosque identity, accepted links and time zones",()=>{
 assert.throws(()=>x.parse(feed,"e506c6f0-6678-4eda-a22a-afa1dc52a9b2",x.DEFAULT_ZONE));
 assert.equal(x.parseLink(x.HOST+"/timingscreen/"+x.DEFAULT_ID+"/"),x.DEFAULT_ID);
 assert.equal(x.parseLink("https://wrong.example/timingscreen/"+x.DEFAULT_ID),null);
 assert.equal(x.parseLink("https://time.my-masjid.com.evil.example/timingscreen/"+x.DEFAULT_ID),null);
 assert.equal(x.parseLink("https://extra@time.my-masjid.com/timingscreen/"+x.DEFAULT_ID),null);
 assert.equal(x.validZone("Europe/Tirane"),true);
 assert.equal(x.validZone("Tirana"),false);
});
test("Synthetic timetable applies Fajr offset",()=>{
 const d=x.timetable(table,"2026-12-11");
 const a=d.adhan.find(e=>e.label==="fajr"),i=d.iqama.find(e=>e.label==="fajr");
 assert.equal(i.at-a.at,30*60000);
 assert.equal(fmt(a),feed.model.salahTimings.find(r=>r.month===12&&r.day===11).fajr[0].salahTime);
});
test("Friday retains Dhuhr adhan, replaces only its iqama",()=>{
 const d=x.timetable(table,"2026-12-11");
 assert.ok(d.adhan.some(e=>e.label==="dhuhr"));
 assert.ok(!d.adhan.some(e=>e.label==="jumuah"));
 assert.ok(d.iqama.some(e=>e.label==="jumuah"));
 assert.ok(!d.iqama.some(e=>e.label==="dhuhr"));
});
test("sunrise appears after Fajr iqama and clears at sunrise",()=>{
 const d=x.timetable(table,"2026-12-11"),f=d.iqama.find(e=>e.label==="fajr");
 assert.equal(x.view(table,f.at-1000).mode,"prayer");
 assert.equal(x.view(table,f.at).mode,"sunrise");
 assert.equal(x.view(table,f.at).nextAdhan.at,d.sunrise.at);
 assert.equal(x.view(table,f.at).nextIqama,null);
 assert.equal(x.view(table,d.sunrise.at).mode,"prayer");
 assert.equal(x.view(table,d.sunrise.at).nextAdhan.label,"dhuhr");
 assert.equal(d.sunset.at,d.adhan.find(e=>e.label==="maghrib").at);
});
test("different configured advances trigger independently, with no at-time alert",()=>{
 const d=x.timetable(table,"2026-12-11");
 const a=d.adhan.find(e=>e.label==="fajr"),i=d.iqama.find(e=>e.label==="fajr");
 const settings={adhan:{lead:15,enabled:true,atTime:false},iqama:{lead:12,enabled:true,atTime:false}};
 const rows=[...x.reminders(table,a.at-16*60000,a.at-14*60000,settings), ...x.reminders(table,i.at-13*60000,i.at-11*60000,settings)];
 assert.deepEqual(rows.map(e=>[e.e.kind,e.lead,e.when]),[["adhan",15,a.at-15*60000],["iqama",12,i.at-12*60000]]);
 assert.notEqual(rows[0].id,rows[1].id);
 assert.equal(x.reminders(table,a.at-1,a.at,settings).length,0);
 settings.adhan.enabled=false;
 assert.deepEqual(x.reminders(table,a.at-16*60000,a.at-14*60000,settings),[]);
 assert.deepEqual(x.reminders(table,i.at-13*60000,i.at-11*60000,settings).map(e=>e.e.kind),["iqama"]);
});
test("rolls forward after the last event and never renders negative time",()=>{
 const d=x.timetable(table,"2026-12-11"),last=d.iqama.at(-1);
 assert.equal(x.view(table,last.at+1).nextAdhan.date,"2026-12-12");
 assert.equal(x.remaining(last.at,last.at+10000),"00:00:00");
 assert.equal(x.remaining(last.at,last.at-3600100),"01:00:01");
});
test("Tirana DST uses the mosque zone rather than system zone",()=>{
 assert.equal(new Date(x.toEpoch("2026-03-28",300,x.DEFAULT_ZONE)).toISOString(),"2026-03-28T04:00:00.000Z");
 assert.equal(new Date(x.toEpoch("2026-03-29",300,x.DEFAULT_ZONE)).toISOString(),"2026-03-29T03:00:00.000Z");
 assert.equal(x.toEpoch("2026-03-29",150,x.DEFAULT_ZONE),null);
 assert.equal(x.onDate(Date.parse("2026-06-01T22:10:00Z"),x.DEFAULT_ZONE),"2026-06-02");
});
test("published iqama mode and missing times do not fall through to guesses",()=>{
 const f=structuredClone(feed);f.model.masjidSettings.standardIqamahCalculation=true;
 const ops=f.model.salahTimings.find(r=>r.month===12&&r.day===11);
 ops.fajr[0].iqamahTime="07:10";ops.asr[0].iqamahTime="";
 const d=x.timetable(x.parse(f,x.DEFAULT_ID,x.DEFAULT_ZONE),"2026-12-11");
 assert.equal(fmt(d.iqama.find(e=>e.label==="fajr")),"07:10");
 assert.ok(!d.iqama.some(e=>e.label==="asr"));
});
