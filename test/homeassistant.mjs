// Nachgebautes Home Assistant (WebSocket ohne Zusatzpaket) für den Emulatortest: Strom 0,4 kWh und Wasser 0,01 m³ je Stunde
import http from 'node:http'; import crypto from 'node:crypto'
const H=3600e3
const srv=http.createServer((q,r)=>{r.statusCode=404;r.end()})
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
