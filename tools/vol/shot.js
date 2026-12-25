// node shot.js w h ss "t:alt,t:alt" sortie
const {chromium}=require('playwright'),http=require('http'),fs=require('fs'),path=require('path');
const [w,h,ss,list,out]=process.argv.slice(2);
(async()=>{const s=http.createServer((q,r)=>{const f=path.join(__dirname,decodeURIComponent(q.url.split('?')[0]));fs.readFile(f,(e,d)=>{r.writeHead(e?404:200,{'content-type':f.endsWith('html')?'text/html':f.endsWith('js')?'text/javascript':'application/octet-stream'});r.end(d||'')})}).listen(0);
const b=await chromium.launch({args:['--use-angle=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist']});const p=await b.newPage();p.on('console',m=>m.text().includes('ReadPixels')||console.log('>',m.text()));p.on('pageerror',e=>console.log('!',e.message,e.stack.split('\n')[1]));
await p.goto(`http://127.0.0.1:${s.address().port}/index.html?w=${w}&h=${h}&ss=${ss}&${process.env.OPT||''}`);await p.waitForFunction('window.pret',null,{timeout:60000});
if(process.env.TRAJ)fs.writeFileSync('/tmp/vol/traj.json',JSON.stringify(await p.evaluate(()=>traj(0,80,.1))));let i=0;for(const e of list.split(',')){const[t,a,...m]=e.split(':').map(Number);await p.evaluate(m=>temps(m[0]||0,m[1]||0,m[2]||0,m[3]||0),m);const T=Date.now();const r=await p.evaluate(([t,a])=>{const r=frame(t,a);return[r,document.getElementById('c').toDataURL('image/jpeg',.93)]},[t,a]);console.log(e,Date.now()-T,'ms',JSON.stringify(r[0]));fs.writeFileSync(`${out}-${i++}.jpg`,Buffer.from(r[1].split(',')[1],'base64'))}
await b.close();s.close()})()
