// node film.js dossier k n : rend une image sur n
const {chromium}=require('playwright'),http=require('http'),fs=require('fs'),path=require('path');const[dir,k,n]=[process.argv[2],+process.argv[3],+process.argv[4]];
const L=[];for(let i=0;i<66*24;i++){const t=i/24;L.push(['a'+String(i).padStart(4,'0'),t,12-17*t/66,0,0,0,0])}for(let i=0;i<7*24;i++)L.push(['b'+String(i).padStart(4,'0'),9+i/24,35,1,1,0,0]);for(let i=0;i<10*24;i++)L.push(['c'+String(i).padStart(4,'0'),41+i/24,-4,.9,0,1,1]);
fs.mkdirSync(dir,{recursive:true});
(async()=>{const s=http.createServer((q,r)=>fs.readFile(path.join(__dirname,q.url.split('?')[0]),(e,d)=>{r.writeHead(e?404:200,{'content-type':q.url.includes('.html')?'text/html':q.url.includes('.js')?'text/javascript':'application/octet-stream'});r.end(d||'')})).listen(0);
const b=await chromium.launch({args:['--use-angle=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist']});const p=await b.newPage();p.on('pageerror',e=>console.log('!',e.message));await p.goto(`http://127.0.0.1:${s.address().port}/index.html?w=1920&h=1080&an=2`);await p.waitForFunction('window.pret');
for(let i=k;i<L.length;i+=n){const[f,t,a,...m]=L[i],o=`${dir}/${f}.jpg`;if(fs.existsSync(o))continue;const d=await p.evaluate(([t,a,m])=>{temps(...m);frame(t,a);return document.getElementById('c').toDataURL('image/jpeg',.94)},[t,a,m]);fs.writeFileSync(o+'.tmp',Buffer.from(d.split(',')[1],'base64'));fs.renameSync(o+'.tmp',o)}
await b.close();s.close();console.log('fini',k)})()
