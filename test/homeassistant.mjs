// Nachgebautes Home Assistant (WebSocket ohne Zusatzpaket) für den Emulatortest: Strom 0,4 kWh und Wasser 0,01 m³ je Stunde
import http from 'node:http'; import crypto from 'node:crypto'
const H=3600e3
// Nachgebautes Zählerheld-Konto: merkt sich Abrechnungen und schreibt mit, welchen Text die App erkannt hat
let bills=[], data=new Map(), rev=0
const srv=http.createServer((q,r)=>{ let b=''; q.on('data',d=>b+=d); q.on('end',()=>{
 const out=(c,o)=>{r.statusCode=c;r.setHeader('content-type','application/json');r.end(JSON.stringify(o))}, p=q.url.replace('/konto/',''), j=b?JSON.parse(b):{}
 if(!q.url.startsWith('/konto/')) return out(404,{})
 console.log('konto',q.method,p)
 if(p=='login') return j.password=='geheim'?out(200,{token:'1.x',email:j.email}):out(401,{message:'E-Mail-Adresse oder Passwort stimmt nicht.'})
 if(q.headers['x-zaehlerheld-token']!='1.x') return out(401,{})
 if(p=='read'){ console.log('erkannt',JSON.stringify(j.text)); const z=n=>{const m=j.text.split('\n').find(l=>l.startsWith(n)); const a=m&&m.match(/\d[\d.]*,\d\d/g); return a?Number(a.at(-1).replace('.','').replace(',','.')):0}
  return out(200,{bill:{from:'2023-01-01',to:'2023-12-31',items:{HEIZUNG:{cost:z('Heizkosten'),usage:null},WASSER:{cost:z('Kaltwasser'),usage:null},MUELL:{cost:z('Müll'),usage:null}},prepaid:null},credits:0}) }
 if(p=='data'){ for(const i of j.items??[]) data.set(i.uid,{...i,rev:++rev}); const l=[...data.values()].filter(i=>i.rev>j.since).sort((a,b)=>a.rev-b.rev); console.log('Abgleich',j.items?.length,'->',l.length); return out(200,{epoch:'e',rev,more:false,items:l}) }
 if(j.bills) for(const n of j.bills){const i=bills.findIndex(x=>x.uid==n.uid); if(i<0) bills.push(n); else if(bills[i].updated<n.updated) bills[i]=n}
 out(200,{bills,credits:1,plus:'31.12.2099'}) }) })
srv.on('upgrade',(q,s)=>{ console.log('verbunden',q.url)
 s.write('HTTP/1.1 101 X\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: '+crypto.createHash('sha1').update(q.headers['sec-websocket-key']+'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64')+'\r\n\r\n')
 const send=o=>{const b=Buffer.from(JSON.stringify(o));const h=b.length<126?Buffer.from([129,b.length]):b.length<65536?Buffer.from([129,126,b.length>>8,b.length&255]):(()=>{const x=Buffer.alloc(10);x[0]=129;x[1]=127;x.writeBigUInt64BE(BigInt(b.length),2);return x})();s.write(Buffer.concat([h,b]))}
 send({type:'auth_required'}); let buf=Buffer.alloc(0)
 s.on('error',()=>{}); s.on('data',d=>{buf=Buffer.concat([buf,d]); while(buf.length>=6){let l=buf[1]&127,o=2; if(l==126){l=buf.readUInt16BE(2);o=4} if(buf.length<o+4+l)return; const k=buf.subarray(o,o+4),p=Buffer.from(buf.subarray(o+4,o+4+l)); p.forEach((_,i)=>p[i]^=k[i%4]); const op=buf[0]&15; buf=buf.subarray(o+4+l); if(op!=1)continue
  const m=JSON.parse(p); console.log(m.type,m.period||'')
  if(m.type=='auth') send(m.access_token=='test'?{type:'auth_ok'}:{type:'auth_invalid'})
  else if(m.type.endsWith('ids')) send({id:m.id,type:'result',success:true,result:[{statistic_id:'sensor.strom',name:'Netzbezug',unit_class:'energy'},{statistic_id:'sensor.wasser',name:'Hauswasser',unit_class:'volume'}]})
  else if(m.type=='subscribe_entities'){const id=m.entity_ids[0],x=Date.now()/3600e3-494000; send({id:m.id,type:'result',success:true,result:null}); send({id:m.id,type:'event',event:{a:{[id]:{s:String(id=='sensor.strom'?12000+x*.4:500+x*.01),a:{unit_of_measurement:id=='sensor.strom'?'kWh':'m³'},c:'x',lc:Date.now()/1000}}}})}
  else {const id=m.statistic_ids[0],v=id=='sensor.strom'?.4:.01,step=m.period=='5minute'?H/12:m.period=='hour'?H:24*H,a=[];for(let t=Date.parse(m.start_time);t<Date.now();t+=step)a.push({start:t,end:t+step,change:v*Math.min(step,Date.now()-t)/H*(.7+.6*Math.random())});send({id:m.id,type:'result',success:true,result:{[id]:a}})}
 }})})
srv.listen(8123,'127.0.0.1',()=>console.log('bereit'))
