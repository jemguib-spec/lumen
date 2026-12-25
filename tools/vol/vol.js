// Prototype du vol : mêmes shaders (GLSL ES 1.0) que ceux que la TV exécutera.
const Q=new URLSearchParams(location.search),W=+(Q.get('w')||1280),H=+(Q.get('h')||720),c=document.getElementById('c');c.width=W;c.height=H;
const gl=c.getContext('webgl',{antialias:Q.get('aa')!='0',preserveDrawingBuffer:true,alpha:false});gl.getExtension('OES_element_index_uint');const aniso=gl.getExtension('EXT_texture_filter_anisotropic');
const COMMON=`precision highp float;
uniform vec3 cam,sun,sunCol,zen,horS,horA,amb;uniform float fogD,night,time,couv,hiver;uniform sampler2D tapis;
vec3 skyBase(vec3 d){float s=pow(.5+.5*dot(normalize(d.xz+1e-5),normalize(sun.xz)),3.);vec3 h=mix(horA,horS,s);float y=max(d.y,0.);vec3 c=mix(h,zen,1.-exp(-y*4.2));
 float g=max(dot(d,sun),0.);return c+horS*(pow(g,6.)*.22+pow(g,40.)*.5)*smoothstep(-.14,.03,sun.y);}
vec3 haze(vec3 col,vec3 p){vec3 v=p-cam;float l=length(v);vec3 d=v/l;float low=exp(-max(p.y-cam.y+30.,0.)*.004);float f=1.-exp(-pow(l*fogD,1.25)*(.55+.6*low));f=max(f,smoothstep(3300.,4300.,l));
 vec3 h=skyBase(vec3(d.x,max(d.y,.015),d.z));return mix(col,h*mix(vec3(.80,.9,1.06),vec3(1.),smoothstep(.2,.95,f)),f);}
uniform vec4 lamp[4];uniform float lit;
vec3 lampes(vec3 p,vec3 n){vec3 s=vec3(0.);for(int i=0;i<4;i++){vec3 q=lamp[i].xyz-p;float d=dot(q,q);s+=lamp[i].w*max(dot(n,q)/sqrt(d)*.7+.3,0.)/(1.+d*.06);}return s*lit*vec3(1.,.47,.15);}
vec3 film(vec3 c){c*=1.08;c=max(mix(vec3(dot(c,vec3(.25,.6,.15))),c,1.14),0.);c=(c*(2.51*c+.03))/(c*(2.43*c+.59)+.14);return pow(clamp(c,0.,1.),vec3(1./2.2));}
`;
const SH={
terrain:[`precision highp float;attribute vec3 pos;uniform mat4 vp;uniform vec2 off;varying vec3 P;void main(){P=vec3(pos.x+off.x,pos.y,pos.z+off.y);gl_Position=vp*vec4(P,1.);}`,COMMON+`varying vec3 P;uniform sampler2D pente,sol,grain,hor;uniform float clip,lacY,saison;
void main(){if(P.y<clip)discard;vec2 u=P.xz/6144.;vec4 a=texture2D(pente,u);vec3 s=texture2D(sol,u).rgb;float L=length(P-cam);
 vec3 n;n.xz=a.rg*2.-1.;n.y=sqrt(max(1.-dot(n.xz,n.xz),.02));vec3 w=pow(abs(n),vec3(4.));w/=w.x+w.y+w.z;
 vec3 gx=texture2D(grain,P.zy/46.).rgb,gz=texture2D(grain,P.xy/46.).rgb,gy=texture2D(grain,P.xz/46.).rgb;
 vec3 gx2=texture2D(grain,P.zy/9.1).rgb,gz2=texture2D(grain,P.xy/9.1).rgb;vec3 far=texture2D(grain,(P.xz+P.y*vec2(.5,.8))/260.).rgb;
 vec3 g=gx*w.x+gz*w.z+gy*w.y,g2=gx2*w.x+gz2*w.z+gy*w.y;float near=1.-smoothstep(40.,420.,L);
 vec3 t1=texture2D(tapis,P.xz/38.).rgb,t2=texture2D(tapis,P.xz/7.3).rgb,t3=texture2D(tapis,P.xz/420.).rgb;
 float rockB=(g.b-.5)*1.3+(g2.b-.5)*near*1.1+(far.b-.5)*.9;
 vec3 rock=mix(vec3(.105,.098,.098),vec3(.27,.245,.225),clamp(.5+rockB,0.,1.))*mix(vec3(1.05,.98,.9),vec3(.92,.98,1.06),t3.g);
 vec3 grass=mix(vec3(.075,.10,.028),vec3(.17,.17,.055),clamp((t1.g-.3)*1.3+(t2.g-.5)*.9*near,0.,1.))*(.75+.5*t3.b);
 float cime=t1.r;vec3 wood=mix(vec3(.006,.014,.010),vec3(.032,.060,.030),cime*(.6+.8*t3.g))*(1.+(t2.b-.5)*near);
 float fw=smoothstep(.35,.65,s.r+(t1.g-.5)*.5),gw=smoothstep(.35,.65,s.b+(t1.g-.5)*.5-(g.b-.5)*.4);
 float sn=smoothstep(.38,.62,s.g+hiver*(1.05*smoothstep(.45,.80,n.y+(g.b-.5)*.35)-.1)+(g.b-.5)*-.5+(g2.b-.5)*-.35*near);
 vec3 col=mix(rock,grass,gw);float rough=(1.-gw)*(1.-sn*.8);
 vec3 nn=n;nn+=((gx.r-.5)*vec3(0,0,1)+(gx.g-.5)*vec3(0,1,0))*w.x*rough*1.9+((gz.r-.5)*vec3(1,0,0)+(gz.g-.5)*vec3(0,1,0))*w.z*rough*1.9+vec3(gy.r-.5,0.,gy.g-.5)*w.y*.7+vec3(far.r-.5,0.,far.g-.5)*rough*1.;
 nn+=((gx2.r-.5)*vec3(0,0,1)+(gx2.g-.5)*vec3(0,1,0))*w.x*rough*near*1.4+((gz2.r-.5)*vec3(1,0,0)+(gz2.g-.5)*vec3(0,1,0))*w.z*rough*near*1.4;
 float farw=smoothstep(330.,560.,L);col=mix(col,mix(mix(col,vec3(.028,.030,.016),.85),wood,farw),fw);nn+=fw*farw*vec3(t1.r-.5,0.,t1.g-.5)*.8;
 float wet=smoothstep(4.5,1.,abs(P.y-lacY))*(1.-fw);col=mix(col,vec3(.12,.11,.095)*(.6+.8*g.b),wet*.8);
 nn=normalize(nn);col=mix(col,vec3(.80,.84,.90),sn*(1.-fw*mix(.75,.42,hiver))*(1.-wet));
 float hz=texture2D(hor,u).r*2.;float sh=smoothstep(-.03,.05,sun.y-hz);
 float d=max(dot(nn,sun),0.);d=mix(d,d*.5+.08,fw*farw);float sky=(.55+.45*nn.y)*a.b;
 vec3 c=col*(sunCol*d*sh+amb*sky+horS*.10*max(dot(nn,normalize(vec3(sun.x,.15,sun.z))),0.)*a.b+lampes(P,nn));
 gl_FragColor=vec4(film(haze(c,P)),1.);}`],
tree:[`precision highp float;attribute vec4 pos;attribute vec4 inf;uniform mat4 vp;uniform vec2 off;uniform vec3 cam;uniform float time;varying vec3 P;varying vec2 uv;varying vec2 q;varying float fade;
void main(){vec3 b=vec3(pos.x+off.x,pos.y,pos.z+off.y);vec2 d=normalize(cam.xz-b.xz);vec2 r=vec2(-d.y,d.x);float L=distance(cam,b);fade=1.-smoothstep(430.,600.,L);float s=pos.w*mix(.55,1.,fade);
 float sway=sin(time*1.3+b.x*.21+b.z*.17)*.012*inf.y*inf.y;b.xz+=r*(inf.x*.25+sway)*s*2.*.5*2.;b.y+=inf.y*s;P=b;q=vec2(inf.x,inf.y);uv=vec2((inf.z+.5+inf.x*.49*inf.w)/4.,1.-inf.y*.995);gl_Position=vp*vec4(b,1.);if(fade<=0.)gl_Position=vec4(2.,2.,2.,1.);}`,COMMON+`varying vec3 P;varying vec2 uv,q;varying float fade;uniform sampler2D sapin,hor,sol;uniform float clip;
void main(){if(P.y<clip)discard;vec4 t=texture2D(sapin,uv,-.6);if(t.a<mix(.75,.42,fade))discard;vec2 u=P.xz/6144.;vec2 d=normalize(cam.xz-P.xz);vec3 r=vec3(-d.y,0.,d.x);vec3 n=normalize(r*(q.x*1.5)+vec3(d.x,0.,d.y)*.55+vec3(0.,.5,0.));
 float v=texture2D(tapis,P.xz/420.).g;vec3 col=mix(vec3(.010,.024,.014),vec3(.040,.066,.036),clamp(t.r*1.5,0.,1.))*(.7+.7*v)*mix(.45,1.15,q.y);
 float sn=texture2D(sol,u).g;col=mix(col,vec3(.7,.75,.82),clamp(t.b*smoothstep(.2,.7,sn+hiver)*.9+hiver*t.r*.22,0.,1.));
 float hz=texture2D(hor,u).r*2.;float sh=smoothstep(-.03,.05,sun.y-hz-(1.-q.y)*.05);
 float thru=pow(max(dot(normalize(P-cam),sun),0.),5.);
 vec3 c=col*(sunCol*sh*(max(dot(n,sun),0.)*1.15+.10+thru*.4*t.r)+amb*(.35+.75*q.y));gl_FragColor=vec4(film(haze(c,P)),1.);}`],
sky:[`attribute vec2 pos;varying vec2 s;void main(){s=pos;gl_Position=vec4(pos,.99999,1.);}`,COMMON+`varying vec2 s;uniform mat4 inv;uniform float stars;
float cl(vec2 p){float a=texture2D(tapis,p).g*.62+texture2D(tapis,p*2.7+.3).g*.27+texture2D(tapis,p*7.1+.7).g*.11;return a;}
void main(){vec4 v=inv*vec4(s,1.,1.);vec3 d=normalize(v.xyz/v.w-cam);vec3 c=skyBase(d);
 float g=max(dot(d,sun),0.);c+=sunCol*(smoothstep(.99985,.99995,g)*9.+pow(g,900.)*.8)*smoothstep(-.03,.0,d.y);
 if(d.y>.004){vec2 p=d.xz/(d.y+.10)*.075+vec2(time*.00035,time*.0001)+.13;vec2 L=normalize(sun.xz)*.012;
  float a=cl(p),b=cl(p+L);float band=texture2D(tapis,p*.23+.4).b;float k=smoothstep(.50-couv*.35,.72-couv*.25,a+(band-.5)*.55);
  float lit=clamp(.55+(a-b)*7.,0.,1.);float e=smoothstep(.0,.16,d.y);vec3 h=skyBase(vec3(d.x,.02,d.z));
  vec3 under=mix(h*.62,zen*1.6+.15*h,.45),hi=h*.75+sunCol*.42*(.45+.75*pow(g,3.))+horS*.30;vec3 cc=mix(under,hi,lit);c=mix(c,cc,k*e*.88);
  vec2 q2=d.xz/(d.y+.25)*vec2(.05,.16);float ci=smoothstep(.5,.85,texture2D(tapis,q2+.6).g*.7+texture2D(tapis,q2*3.1).g*.3)*e;c=mix(c,hi,ci*.35*(1.-k));
 }
 if(stars>0.){vec2 sp=d.xz/(d.y+.35)*62.;vec2 id=floor(sp);float r=fract(sin(dot(id,vec2(127.1,311.7)))*43758.5);vec2 o=vec2(fract(r*91.),fract(r*47.))*.6+.2;c+=stars*step(.86,r)*smoothstep(.09,.0,length(fract(sp)-o))*(.35+fract(r*13.))*vec3(.8,.9,1.)*smoothstep(.02,.3,d.y);}
 gl_FragColor=vec4(film(c),1.);}`],
water:[`precision highp float;attribute vec2 pos;uniform mat4 vp;uniform float y;varying vec3 P;varying vec4 C;void main(){P=vec3(pos.x,y,pos.y);C=vp*vec4(P,1.);gl_Position=C;}`,COMMON+`varying vec3 P;varying vec4 C;uniform sampler2D refl,grain,hor,relief;uniform float sea,y;
void main(){vec3 v=P-cam;float l=length(v);vec3 d=v/l;vec2 p=P.xz;float t=time;
 vec2 n1=texture2D(tapis,p/23.+vec2(t*.021,t*.013)).gb-.5,n2=texture2D(tapis,p/7.1-vec2(t*.05,-t*.031)).bg-.5,n3=texture2D(tapis,p/2.3+vec2(-t*.11,t*.09)).gb-.5,n4=texture2D(tapis,p/160.+t*.004).bg-.5;
 float gust=smoothstep(.40,.62,texture2D(tapis,p/330.+t*.003).g);vec2 n=(n1*.55+n2*.5*exp(-l/260.)+n3*.32*exp(-l/60.)+n4*.35)*mix(.085,.23,gust)*(1.+sea*.7);
 vec3 N=normalize(vec3(n.x,1.,n.y));vec2 sc=C.xy/C.w*.5+.5;sc+=vec2(n.x*.55,-abs(n.y)*1.1)*(.25+12./(l+25.));
 vec3 R=pow(texture2D(refl,clamp(sc,.002,.998)).rgb,vec3(2.2));R=R/(1.06-R*.55);
 float f=.02+.98*pow(1.-max(dot(-d,N),0.),5.);f=clamp(f,0.,.92);
 vec4 hh=texture2D(relief,p/6144.);float dep=y-((hh.r*255.*256.+hh.g*255.)/65535.*1100.-100.);
 float hz=texture2D(hor,p/6144.).r*2.;float sh=smoothstep(-.03,.05,sun.y-hz);
 vec3 deep=mix(vec3(.006,.030,.038),vec3(.030,.085,.080),exp(-max(dep,0.)*.22))*(amb*1.5+sunCol*.35*sh)*(1.-couv*.45);deep=mix(deep,vec3(dot(deep,vec3(.33)))*vec3(.85,1.,1.1),couv*.6);
 vec3 c=mix(deep,R,f);vec3 hv=normalize(sun-d);float sp=pow(max(dot(normalize(vec3(n.x*1.6,1.,n.y*1.6)),hv),0.),420.);c+=sunCol*sp*3.*sh*(1.-couv);
 c=mix(c,c+amb*.10,smoothstep(1.3,.1,dep)*(.4+n3.x*2.)*exp(-l/90.));gl_FragColor=vec4(film(haze(c,P)),1.);}`],
mesh:[`precision highp float;attribute vec3 pos,nor;attribute vec4 col;uniform mat4 vp;varying vec3 P,N;varying vec4 K;void main(){P=pos;N=nor;K=col;gl_Position=vp*vec4(pos,1.);}`,COMMON+`varying vec3 P,N;varying vec4 K;uniform sampler2D hor;uniform float clip;
void main(){if(P.y<clip)discard;vec3 n=normalize(N);vec3 v=normalize(P-cam);if(dot(n,v)>0.)n=-n;float hz=texture2D(hor,P.xz/6144.).r*2.;float sh=smoothstep(-.03,.05,sun.y-hz);
 vec3 col=K.rgb;float al=K.a;vec3 c;if(al<.3)col=mix(col,vec3(.8,.84,.9),hiver*smoothstep(.45,.75,n.y));if(al>1.5){c=col*lit*(al-1.);}else{float back=pow(max(dot(v,sun),0.),3.)*.35*al;float gr=al>.5?1.:.72+.56*texture2D(tapis,vec2(P.y*.9+P.x*.02,P.x*.05+P.z*.05)).g;c=col*gr*(sunCol*sh*(max(dot(n,sun),0.)+back)+amb*(.6+.4*n.y)+horS*.12+lampes(P,n)*(al>.3?.4:1.));}
 gl_FragColor=vec4(film(haze(c,P)),1.);}`],
glow:[`precision highp float;attribute vec4 pos;attribute vec3 col;uniform mat4 vp;uniform float ph;varying vec3 K;void main(){K=col;gl_Position=vp*vec4(pos.xyz,1.);gl_PointSize=min(pos.w*ph/gl_Position.w,400.);}`,`precision highp float;varying vec3 K;uniform float lit;void main(){float r=length(gl_PointCoord-.5)*2.;float a=pow(max(1.-r,0.),2.6);gl_FragColor=vec4(K*a*lit,1.);}`]
};
const PR={};for(const k in SH){const p=gl.createProgram();SH[k].forEach((s,i)=>{const o=gl.createShader(i?gl.FRAGMENT_SHADER:gl.VERTEX_SHADER);gl.shaderSource(o,s);gl.compileShader(o);if(!gl.getShaderParameter(o,gl.COMPILE_STATUS))console.log('SHADER '+k+' '+gl.getShaderInfoLog(o));gl.attachShader(p,o)});gl.linkProgram(p);if(!gl.getProgramParameter(p,gl.LINK_STATUS))console.log('LINK '+k+gl.getProgramInfoLog(p));PR[k]={p,u:{},a:{}}}
const U=(P,n)=>P.u[n]===undefined?(P.u[n]=gl.getUniformLocation(P.p,n)):P.u[n],A=(P,n)=>P.a[n]===undefined?(P.a[n]=gl.getAttribLocation(P.p,n)):P.a[n];
// --- petites maths
const sub=(a,b)=>[a[0]-b[0],a[1]-b[1],a[2]-b[2]],add=(a,b,k=1)=>[a[0]+b[0]*k,a[1]+b[1]*k,a[2]+b[2]*k],cross=(a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]],dot=(a,b)=>a[0]*b[0]+a[1]*b[1]+a[2]*b[2],norm=a=>{const l=Math.hypot(...a)||1;return[a[0]/l,a[1]/l,a[2]/l]},mix=(a,b,t)=>a.map((x,i)=>x+(b[i]-x)*t),lerp=(a,b,t)=>a+(b-a)*t,ss=(a,b,x)=>{x=Math.min(1,Math.max(0,(x-a)/(b-a)));return x*x*(3-2*x)};
const mul=(a,b)=>{const r=new Float32Array(16);for(let i=0;i<4;i++)for(let j=0;j<4;j++){let s=0;for(let k=0;k<4;k++)s+=a[k*4+j]*b[i*4+k];r[i*4+j]=s}return r};
function inv(m){const a=[...m],r=[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1];for(let i=0;i<4;i++){let p=i;for(let j=i;j<4;j++)if(Math.abs(a[j*4+i])>Math.abs(a[p*4+i]))p=j;for(let k=0;k<4;k++){[a[i*4+k],a[p*4+k]]=[a[p*4+k],a[i*4+k]];[r[i*4+k],r[p*4+k]]=[r[p*4+k],r[i*4+k]]}const d=a[i*4+i];for(let k=0;k<4;k++){a[i*4+k]/=d;r[i*4+k]/=d}for(let j=0;j<4;j++)if(j!=i){const f=a[j*4+i];for(let k=0;k<4;k++){a[j*4+k]-=f*a[i*4+k];r[j*4+k]-=f*r[i*4+k]}}}return new Float32Array(r)}
const persp=(f,asp,n,z)=>new Float32Array([f/asp,0,0,0,0,f,0,0,0,0,(z+n)/(n-z),-1,0,0,2*z*n/(n-z),0]);
function look(e,f,roll){let r=norm(cross(f,[0,1,0])),u=cross(r,f);const c=Math.cos(roll),s=Math.sin(roll);const r2=add(r.map(x=>x*c),u,s),u2=add(u.map(x=>x*c),r,-s);return new Float32Array([r2[0],u2[0],-f[0],0,r2[1],u2[1],-f[1],0,r2[2],u2[2],-f[2],0,-dot(r2,e),-dot(u2,e),dot(f,e),1])}
// --- monde
const SZ=6144;let HM,HN,V,T={},chunks=[],LAC;
const hAt=(x,z)=>{const u=((x/SZ%1)+1)%1*HN,v=((z/SZ%1)+1)%1*HN,i=Math.floor(u),j=Math.floor(v),a=u-i,b=v-j,g=(p,q)=>HM[(q%HN)*HN+p%HN];return (g(i,j)*(1-a)+g(i+1,j)*a)*(1-b)+(g(i,j+1)*(1-a)+g(i+1,j+1)*a)*b};
const img=async n=>createImageBitmap(await(await fetch('data/'+n)).blob(),{premultiplyAlpha:'none',colorSpaceConversion:'none'});
function tex(src,o={}){const t=gl.createTexture();gl.bindTexture(gl.TEXTURE_2D,t);gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL,false);if(src.data)gl.texImage2D(gl.TEXTURE_2D,0,o.f||gl.LUMINANCE,src.w,src.h,0,o.f||gl.LUMINANCE,gl.UNSIGNED_BYTE,src.data);else gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,src);
 gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,o.near?gl.NEAREST:gl.LINEAR);if(o.nomip||o.near)gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,o.near?gl.NEAREST:gl.LINEAR);else{gl.generateMipmap(gl.TEXTURE_2D);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR_MIPMAP_LINEAR);if(aniso&&!o.noan)gl.texParameterf(gl.TEXTURE_2D,aniso.TEXTURE_MAX_ANISOTROPY_EXT,+(Q.get('an')||4))}
 if(o.clamp){gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE)}return t}
const buf=(d,t=gl.ARRAY_BUFFER)=>{const b=gl.createBuffer();gl.bindBuffer(t,b);gl.bufferData(t,d,gl.STATIC_DRAW);return b};
const CQ=64,CM=CQ*6,LODS=[1,2,4,8];let IDX=[];
function horizon(az){const n=1024,m=SZ/n,o=new Uint8Array(n*n),dx=Math.sin(az),dz=Math.cos(az);const st=[];for(let d=9;d<2600;d*=1.13)st.push(d);
 for(let j=0;j<n;j++)for(let i=0;i<n;i++){const x=i*m,z=j*m,h=HM[(j)*HN+(i)]+2;let b=0;for(const d of st){const I=((x+dx*d)/m|0)&(n-1),J=((z+dz*d)/m|0)&(n-1),t=(HM[J*HN+I]-h)/d;if(t>b)b=t}const s=b/Math.hypot(1,b);o[j*n+i]=Math.min(255,s/2*255)}return tex({data:o,w:n,h:n})}
let chalB,chalN,glowB,glowN;const LAMPS=[];
function box(o,x,y,z,a,sx,sy,sz,col,top){}
async function init(){V=await(await fetch('data/vol.json')).json();LAC=V.lac;const r=await img('relief.png');HN=r.width;const cv=new OffscreenCanvas(HN,HN),k=cv.getContext('2d');k.drawImage(r,0,0);const px=k.getImageData(0,0,HN,HN).data;HM=new Float32Array(HN*HN);for(let i=0;i<HN*HN;i++)HM[i]=(px[i*4]*256+px[i*4+1])/65535*V.haut-100;
 T.relief=tex(r,{near:1});T.pente=tex(await img('pente.png'));T.sol=tex(await img('sol.png'));T.grain=tex(await img('grain.png'));T.tapis=tex(await img('tapis.png'));T.sapin=tex(await img('sapins.png'),{clamp:1,noan:1});
 const NC=HN/CQ;for(let cj=0;cj<NC;cj++)for(let ci=0;ci<NC;ci++){const S=CQ+3,d=new Float32Array(S*S*3);let lo=1e9,hi=-1e9;for(let j=0;j<S;j++)for(let i=0;i<S;i++){const ii=Math.min(CQ,Math.max(0,i-1)),jj=Math.min(CQ,Math.max(0,j-1)),h=HM[((cj*CQ+jj)%HN)*HN+(ci*CQ+ii)%HN],sk=(i==0||j==0||i==S-1||j==S-1);lo=Math.min(lo,h);hi=Math.max(hi,h);d.set([(ci*CQ+ii)*6,h-(sk?45:0),(cj*CQ+jj)*6],(j*S+i)*3)}chunks.push({x:ci*CM,z:cj*CM,lo,hi,b:buf(d),tr:[]})}
 for(const s of LODS){const S=CQ+3,ax=[0];for(let i=0;i<=CQ;i+=s)ax.push(i+1);ax.push(S-1);const o=[];for(let j=0;j+1<ax.length;j++)for(let i=0;i+1<ax.length;i++){const a=ax[j]*S+ax[i],b=ax[j]*S+ax[i+1],c=ax[j+1]*S+ax[i],d=ax[j+1]*S+ax[i+1];o.push(a,c,b,b,c,d)}IDX.push({b:buf(new Uint32Array(o),gl.ELEMENT_ARRAY_BUFFER),n:o.length})}
 const tr=new Float32Array(await(await fetch('data/arbres.bin')).arrayBuffer());for(let i=0;i<tr.length;i+=4){const x=tr[i],z=tr[i+2];if(Math.hypot(x-1219,z-1452)<17||Math.hypot(x-1203,z-1507)<14||Math.hypot(x-1222,z-1396)<14||(x>1222&&x<1262&&z>1425&&z<1490))continue;const q=chunks[Math.min(NC-1,z/CM|0)*NC+Math.min(NC-1,x/CM|0)];q.tr.push(i)}
 for(const q of chunks){if(!q.tr.length)continue;const d=new Float32Array(q.tr.length*4*8),ix=new Uint32Array(q.tr.length*6);q.tr.forEach((i,k)=>{const s=tr[i+3],v=Math.floor(s/100),sz=s-v*100,fl=(k&1)?1:-1;[[-1,0],[1,0],[1,1],[-1,1]].forEach((e,m)=>d.set([tr[i],tr[i+1],tr[i+2],sz,e[0],e[1],v,fl],(k*4+m)*8));ix.set([0,1,2,0,2,3].map(o=>k*4+o),k*6)});q.tb=buf(d);q.ti=buf(ix,gl.ELEMENT_ARRAY_BUFFER);q.tn=ix.length}
 quad=buf(new Float32Array([-1,-1,3,-1,-1,3]));
 // eau : le lac en éventail, la mer en grille lâche
 const L=[];for(let i=0;i<64;i++){const a=i/64*2*Math.PI,b=(i+1)/64*2*Math.PI;L.push(1960,1500,1960+980*Math.cos(b),1500+600*Math.sin(b),1960+980*Math.cos(a),1500+600*Math.sin(a))}lacB=buf(new Float32Array(L));lacN=L.length/2;const Z=[];for(let i=-1;i<2;i++)for(let j=-1;j<2;j++){const x=i*SZ,z=j*SZ+4000,x2=x+SZ,z2=z+2200;Z.push(x,z,x,z2,x2,z,x2,z,x,z2,x2,z2)}merB=buf(new Float32Array(Z));merN=Z.length/2;
 village();window.pret=true}
let quad,lacB,lacN,merB,merN;
// --- chalets, ponton
const POST=[1270,0,1478];
function village(){const o=[],g=[];const tri=(a,b,c,k)=>{const n=norm(cross(sub(b,a),sub(c,a)));for(const p of[a,b,c])o.push(...p,...n,...k)},qd=(a,b,c,d,k)=>{tri(a,b,c,k);tri(a,c,d,k)};
 const bx=(f,x0,y0,z0,x1,y1,z1,k)=>{const p=(x,y,z)=>f(x,y,z),v=[p(x0,y0,z0),p(x1,y0,z0),p(x1,y1,z0),p(x0,y1,z0),p(x0,y0,z1),p(x1,y0,z1),p(x1,y1,z1),p(x0,y1,z1)];for(const q of[[0,1,2,3],[5,4,7,6],[4,0,3,7],[1,5,6,2],[3,2,6,7],[4,5,1,0]])qd(...q.map(i=>v[i]),k)};
 const wood=[.10,.055,.030,0],dark=[.045,.028,.020,0],roof=[.060,.052,.050,0],stone=[.17,.16,.15,0];
 for(const[cx,,cz,w,a]of V.chalets){const y=hAt(cx,cz)-.4,ca=Math.cos(a),sa=Math.sin(a),f=(x,h,z)=>[cx+x*ca-z*sa,y+h,cz+x*sa+z*ca];const hx=w*.62,hz=w*.5,H1=w*.62,R=w*.40,ov=w*.17; // façade vers +x (le lac)
  bx(f,-hx,-3,-hz,hx,1.3,hz,stone);bx(f,-hx,1.3,-hz,hx,H1,hz,wood);for(const s of[-1,1]){tri(f(s*hx,H1,-hz),f(s*hx,H1,hz),f(s*hx,H1+R,0),wood)}
  for(const s of[-1,1]){const e=.35,A=[-hx-ov,H1-ov*R/hz,s*(hz+ov)],B=[hx+ov*1.3,H1-ov*R/hz,s*(hz+ov)],C2=[hx+ov*1.3,H1+R,0],D=[-hx-ov,H1+R,0],up=p=>f(p[0],p[1]+e,p[2]),dn=p=>f(...p);qd(up(A),up(B),up(C2),up(D),roof);qd(dn(A),dn(B),dn(C2),dn(D),dark);qd(up(B),dn(B),dn(C2),up(C2),wood);qd(up(A),dn(A),dn(B),up(B),dark);qd(up(A),dn(A),dn(D),up(D),wood)}
  bx(f,-w*.15,H1,-w*.28,w*.02,H1+R+1.1,-w*.12,stone);
  bx(f,hx,H1*.50,-hz-.2,hx+1.35,H1*.50+.18,hz+.2,dark);bx(f,hx+1.25,H1*.50+.95,-hz-.2,hx+1.35,H1*.50+1.05,hz+.2,wood);for(let i=0;i<=16;i++){const z=-hz-.2+(2*hz+.3)*i/16;bx(f,hx+1.27,H1*.5,z,hx+1.33,H1*.5+1,z+.07,wood)}
  const win=(x,y0,z,ww,hh,k)=>{const e=x>0?.06:-.06;bx(f,x-.02,y0-.12,z-ww/2-.12,x+e*.6,y0+hh+.12,z+ww/2+.12,dark);for(const s of[-1,1]){const a0=z+(s<0?-ww/2:.05),b0=z+(s<0?-.05:ww/2);for(const t of[0,1]){const c0=y0+t*hh*.52,d0=c0+hh*.48;qd(f(x+e,c0,a0),f(x+e,c0,b0),f(x+e,d0,b0),f(x+e,d0,a0),[1.0*k,.50*k,.17*k,2.+t*.35])}}const p=f(x+e*4,y0+hh*.5,z);g.push(...p,ww*5.5,.30*k,.125*k,.035*k)};
  LAMPS.push(...f(hx+4,2.4,0),w*.16);const u=w*.13;win(hx,1.9,-hz*.55,u*1.2,u*1.1,1);win(hx,1.9,hz*.52,u*1.2,u*1.1,.85);win(hx,H1*.5+.5,-hz*.42,u,u*1.35,.8);win(hx,H1*.5+.5,hz*.42,u,u*1.35,1);win(hx,H1+R*.18,0,u*.8,u*.8,.7);
  {const s=1;for(const x of[-hx*.45,hx*.4]){const z=hz+.06;qd(f(x-u*.5,2,z),f(x+u*.5,2,z),f(x+u*.5,2+u,z),f(x-u*.5,2+u,z),[1,.5,.17,2.1]);g.push(...f(x,2+u*.5,z+.3),u*5,.26,.11,.03)}}}
 // le ponton, dans l'axe de la grande maison
 const y=LAC+1.05,a=[1238,1461],b=[1271,1476],l=Math.hypot(b[0]-a[0],b[1]-a[1]),ex=(b[0]-a[0])/l,ez=(b[1]-a[1])/l,f=(x,h,z)=>[a[0]+ex*x-ez*z,y+h,a[1]+ez*x+ex*z],pl=[.13,.105,.085,0];for(let x=0;x<l;x+=.32)bx(f,x,0,-1.1,x+.28,.09,1.1,pl);
 for(let x=2;x<=l;x+=l/6-.33)for(const s of[-1,1])bx(f,x-.12,-7,s*1.15-.12,x+.12,.55,s*1.15+.12,[.075,.06,.05,0]);
 const p=f(l-.5,0,1.35);bx(f,l-.5-.13,-7,1.22,l-.5+.13,1.25,1.48,[.085,.068,.055,0]);POST[0]=p[0];POST[1]=y+1.25;POST[2]=p[2];
 const q=f(l*.45,0,-1.2);bx(f,l*.45-.06,0,-1.26,l*.45+.06,2.3,-1.14,dark);bx(f,l*.45-.13,2.3,-1.33,l*.45+.13,2.62,-1.07,[1,.55,.2,2.6]);LAMPS.push(q[0],y+2.4,q[2],1.1);g.push(q[0],y+2.45,q[2],3.2,.5,.23,.07);
 chalB=buf(new Float32Array(o));chalN=o.length/10;glowB=buf(new Float32Array(g));glowN=g.length/7}
// --- oiseaux : une mouette, ailes à deux articulations. fl = phase, amp = ampleur, fold = ailes repliées
function bird(o,p,fw,bank,fl,amp,fold,sc,pitch,head){let f=norm(fw),r=norm(cross(f,[0,1,0])),u=cross(r,f);{const c=Math.cos(pitch),s=Math.sin(pitch);const f2=add(f.map(x=>x*c),u,s);u=add(u.map(x=>x*c),f,-s);f=f2}{const c=Math.cos(bank),s=Math.sin(bank);const r2=add(r.map(x=>x*c),u,s);u=add(u.map(x=>x*c),r,-s);r=r2}
 const T3=(x,y,z)=>add(add(add(p,r,x*sc),u,y*sc),f,z*sc),white=[.62,.63,.66,.6],grey=[.20,.22,.26,.8],black=[.015,.015,.02,.8],org=[.75,.28,.03,.6];
 const smoothMesh=(g,n,m,col)=>{const V2=[],N=[];for(let i=0;i<=n;i++)for(let j=0;j<=m;j++)V2.push(g(i/n,j/m));const at=(i,j)=>V2[Math.min(n,Math.max(0,i))*(m+1)+Math.min(m,Math.max(0,j))];for(let i=0;i<=n;i++)for(let j=0;j<=m;j++)N.push(norm(cross(sub(at(i+1,j),at(i-1,j)),sub(at(i,j+1),at(i,j-1)))));const w=T=>[...T];for(let i=0;i<n;i++)for(let j=0;j<m;j++)for(const[a,b]of[[0,0],[1,0],[1,1],[0,0],[1,1],[0,1]]){const k=(i+a)*(m+1)+j+b;o.push(...V2[k],...N[k],...col((i+a)/n,(j+b)/m))}};
 // corps : du bec à la queue. Posé, la tête se lève.
 const up=fold*.10,prof=[[.31,.004],[.285,.018],[.255,.042],[.215,.056],[.17,.056],[.11,.075],[.02,.098],[-.09,.092],[-.19,.060],[-.28,.030],[-.34,.012]];
 smoothMesh((a,b)=>{const x=a*(prof.length-1),i=Math.min(prof.length-2,Math.floor(x)),t=x-i,z=lerp(prof[i][0],prof[i+1][0],t),R=lerp(prof[i][1],prof[i+1][1],t),an=b*2*Math.PI;const hd=ss(.09,.22,z),lift=hd*(up*1.25+.02)-.02*ss(-.1,-.3,z)*fold,back=hd*fold*.075,turn=hd*head;let X=Math.cos(an)*R*(z<-.2?1.5:.95),Y=Math.sin(an)*R*(z<-.25?.5:1),ZZ=z-back;const dz=ZZ-.13;const c=Math.cos(turn),s=Math.sin(turn);return T3(X*c+dz*s,Y+lift,.13+dz*c-X*s)},20,12,(a,b)=>a<.10?org:white);
 smoothMesh((a,b)=>T3((b-.5)*lerp(.05,.20*(1-.55*fold),a),.012-.03*a*fold-.03*a*(b-.5)*(b-.5),lerp(-.24,-.44,a)+.05*Math.abs(b-.5)*a),4,4,a=>white);
 if(Math.abs(head)>=0)for(const s of[-1,1]){const e=T3(0,0,0)}
 // ailes
 const beat=Math.sin(fl)*amp,beat2=Math.sin(fl-.95)*amp,th1=lerp(beat*.75+.10,-.35,fold),th2=lerp(th1*.35+beat2*.85-.08,-.35,fold),sw=lerp(.16+.30*Math.max(0,Math.cos(fl))*amp*.7,1.0,fold);
 for(const s of[-1,1])smoothMesh((a,b)=>{ // a : le long de l'aile, b : du bord d'attaque au bord de fuite
  const L1=.27,L2=.43,x=a*(L1+L2);let px,py,pz;if(x<L1){px=x*Math.cos(th1);py=x*Math.sin(th1);pz=.055*(x/L1)}else{const y=x-L1;px=L1*Math.cos(th1)+y*Math.cos(th2);py=L1*Math.sin(th1)+y*Math.sin(th2);pz=.055-y*sw*.75-y*y*.28}
  const ch=(x<L1?lerp(.175,.165,x/L1):.165*Math.pow(1-Math.pow((x-L1)/L2,2.1),.62)+.006),cam=.020*Math.sin(b*Math.PI)*(1-a*.6),tw=Math.cos(fl)*amp*a*.22;
  let P3=[px+.045,py+.045+cam-(b-.3)*ch*tw,pz+.065-b*ch];
  if(fold>0){const F=[.072+.022*Math.sin(a*2.6)-.055*ss(.5,1,a),.070-b*.095*(1-a*.65)-.02*a+.012,.10-a*.50];P3=mix(P3,F,ss(0,1,fold))}
  return T3(P3[0]*s,P3[1],P3[2])},14,4,(a,b)=>a>.86-.1*b*0?black:mix(grey,b>.78?white:grey,.8));
 if(fold>.6)for(const s of[-1,1]){const a=T3(s*.03,-.08,-.02),b=T3(s*.03,-.17,-.02),k=T3(s*.045,-.17,-.02),l=T3(s*.045,-.08,-.02);const n=f.map(x=>-x);for(const q of[a,b,k,a,k,l])o.push(...q,...n,...org)}
}
// --- lumière selon la hauteur du soleil (degrés)
const KEY=[[-12,[0,0,0],[.006,.011,.034],[.030,.044,.095],[.016,.026,.066],[.030,.043,.088]],[-6,[0,0,0],[.022,.040,.118],[.36,.20,.19],[.060,.075,.17],[.095,.122,.215]],[-2,[.05,.012,.005],[.055,.095,.24],[.95,.43,.22],[.20,.18,.30],[.13,.145,.22]],[2,[1.9,.70,.24],[.080,.150,.37],[1.25,.56,.27],[.36,.34,.46],[.19,.22,.31]],[8,[3.1,1.72,.82],[.085,.20,.50],[1.12,.66,.38],[.44,.48,.62],[.21,.28,.41]],[20,[3.2,2.6,1.9],[.095,.235,.58],[.72,.74,.78],[.46,.60,.82],[.24,.34,.50]],[60,[3.5,3.2,2.8],[.08,.22,.58],[.52,.68,.88],[.44,.62,.88],[.25,.37,.55]]];
function light(alt){let i=0;while(i<KEY.length-2&&alt>KEY[i+1][0])i++;const a=KEY[i],b=KEY[i+1],t=Math.min(1,Math.max(0,(alt-a[0])/(b[0]-a[0])));return[1,2,3,4,5].map(k=>mix(a[k],b[k],t))}
// --- cible de reflet
const FB={};function target(w,h){const f=gl.createFramebuffer(),t=gl.createTexture(),d=gl.createRenderbuffer();gl.bindTexture(gl.TEXTURE_2D,t);gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,w,h,0,gl.RGBA,gl.UNSIGNED_BYTE,null);for(const k of[gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER])gl.texParameteri(gl.TEXTURE_2D,k,gl.LINEAR);for(const k of[gl.TEXTURE_WRAP_S,gl.TEXTURE_WRAP_T])gl.texParameteri(gl.TEXTURE_2D,k,gl.CLAMP_TO_EDGE);gl.bindRenderbuffer(gl.RENDERBUFFER,d);gl.renderbufferStorage(gl.RENDERBUFFER,gl.DEPTH_COMPONENT16,w,h);gl.bindFramebuffer(gl.FRAMEBUFFER,f);gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,t,0);gl.framebufferRenderbuffer(gl.FRAMEBUFFER,gl.DEPTH_ATTACHMENT,gl.RENDERBUFFER,d);return{f,t,w,h}}
const refl=target(W>>1,H>>1);
const blit=(()=>{const p=gl.createProgram();[[gl.VERTEX_SHADER,'attribute vec2 pos;varying vec2 s;void main(){s=pos*.5+.5;gl_Position=vec4(pos,0.,1.);}'],[gl.FRAGMENT_SHADER,`precision highp float;varying vec2 s;void main(){float v=dot(s-.5,s-.5);gl_FragColor=vec4(vec3(1.-v*.35),1.);}`]].forEach(([k,s])=>{const o=gl.createShader(k);gl.shaderSource(o,s);gl.compileShader(o);gl.attachShader(p,o)});gl.linkProgram(p);return p})();
let S={},horT,horAz=9;const birdB=gl.createBuffer();window.stats={};
function common(P,v){gl.useProgram(P.p);gl.uniform3fv(U(P,'cam'),v.cam);gl.uniform3fv(U(P,'sun'),S.sun);['sunCol','zen','horS','horA','amb'].forEach((n,i)=>gl.uniform3fv(U(P,n),S.l[i]));gl.uniform1f(U(P,'fogD'),S.fog);gl.uniform1f(U(P,'time'),S.t);gl.uniform1f(U(P,'couv'),couv);gl.uniform4fv(U(P,'lamp'),LAMPS);gl.uniform1f(U(P,'hiver'),hiver);gl.uniform1f(U(P,'clip'),v.clip);gl.uniform1f(U(P,'lit'),S.lit);gl.uniformMatrix4fv(U(P,'vp'),false,v.vp);let i=0;for(const n of['tapis','pente','sol','grain','hor','sapin','relief','refl']){const l=U(P,n);if(l){gl.activeTexture(gl.TEXTURE0+i);gl.bindTexture(gl.TEXTURE_2D,n=='hor'?horT:n=='refl'?refl.t:T[n]);gl.uniform1i(l,i++)}}}
const at=(P,n,s,st,o)=>{const l=A(P,n);if(l>=0){gl.enableVertexAttribArray(l);gl.vertexAttribPointer(l,s,gl.FLOAT,false,st*4,o*4)}};
const off=()=>{for(let i=0;i<8;i++)gl.disableVertexAttribArray(i)};
function planes(m){const p=[];for(let i=0;i<3;i++)for(const s of[1,-1])p.push([m[3]+s*m[i],m[7]+s*m[4+i],m[11]+s*m[8+i],m[15]+s*m[12+i]]);return p}
function draw(v,mirror){gl.enable(gl.DEPTH_TEST);gl.disable(gl.BLEND);gl.clear(gl.DEPTH_BUFFER_BIT|gl.COLOR_BUFFER_BIT);
 const pl=planes(v.vp),vis=[];for(const q of chunks)for(let i=-1;i<2;i++)for(let j=-1;j<2;j++){const x=q.x+i*SZ,z=q.z+j*SZ,dx=Math.max(x-v.cam[0],0,v.cam[0]-x-CM),dz=Math.max(z-v.cam[2],0,v.cam[2]-z-CM),d=Math.hypot(dx,dz);if(d>4300)continue;if(q.hi<v.clip)continue;let ok=true;for(const p of pl)if(p[0]*(p[0]>0?x+CM:x)+p[1]*(p[1]>0?q.hi+25:q.lo-45)+p[2]*(p[2]>0?z+CM:z)+p[3]<0){ok=false;break}if(ok)vis.push([d,q,i*SZ,j*SZ])}vis.sort((a,b)=>a[0]-b[0]);
 let P=PR.terrain,tri=0;common(P,v);gl.uniform1f(U(P,'lacY'),Math.hypot((v.cam[0]-1960)/1300,(v.cam[2]-1500)/900)<1?LAC:0);for(const[d,q,ox,oz]of vis){const L=IDX[d<500?0:d<1200?1:d<2400?2:3];gl.uniform2f(U(P,'off'),ox,oz);gl.bindBuffer(gl.ARRAY_BUFFER,q.b);at(P,'pos',3,3,0);gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,L.b);gl.drawElements(gl.TRIANGLES,L.n,gl.UNSIGNED_INT,0);tri+=L.n/3}off();
 P=PR.tree;common(P,v);for(const[d,q,ox,oz]of vis){if(!q.tb||d>600)continue;gl.uniform2f(U(P,'off'),ox,oz);gl.bindBuffer(gl.ARRAY_BUFFER,q.tb);at(P,'pos',4,8,0);at(P,'inf',4,8,4);gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,q.ti);gl.drawElements(gl.TRIANGLES,q.tn,gl.UNSIGNED_INT,0);tri+=q.tn/3}off();
 P=PR.mesh;common(P,v);gl.bindBuffer(gl.ARRAY_BUFFER,chalB);at(P,'pos',3,10,0);at(P,'nor',3,10,3);at(P,'col',4,10,6);gl.drawArrays(gl.TRIANGLES,0,chalN);gl.bindBuffer(gl.ARRAY_BUFFER,birdB);at(P,'pos',3,10,0);at(P,'nor',3,10,3);at(P,'col',4,10,6);gl.drawArrays(gl.TRIANGLES,0,S.birdN);off();
 if(!mirror){P=PR.water;common(P,v);const lakeOn=S.wy>1;for(const[b,n,y,s]of[[lacB,lacN,LAC,0],[merB,merN,0,1]]){gl.uniform1f(U(P,'y'),y);gl.uniform1f(U(P,'sea'),s);gl.bindBuffer(gl.ARRAY_BUFFER,b);at(P,'pos',2,2,0);gl.drawArrays(gl.TRIANGLES,0,n)}off()}
 P=PR.sky;gl.depthFunc(gl.LEQUAL);common(P,v);gl.uniformMatrix4fv(U(P,'inv'),false,inv(v.vp));gl.uniform1f(U(P,'stars'),S.stars);gl.bindBuffer(gl.ARRAY_BUFFER,quad);at(P,'pos',2,2,0);gl.drawArrays(gl.TRIANGLES,0,3);off();
 P=PR.glow;gl.enable(gl.BLEND);gl.blendFunc(gl.ONE,gl.ONE);gl.depthMask(false);gl.useProgram(P.p);gl.uniformMatrix4fv(U(P,'vp'),false,v.vp);gl.uniform1f(U(P,'ph'),v.h*.5*S.f);gl.uniform1f(U(P,'lit'),S.lit);gl.bindBuffer(gl.ARRAY_BUFFER,glowB);at(P,'pos',4,7,0);at(P,'col',3,7,4);gl.drawArrays(gl.POINTS,0,glowN);off();gl.depthMask(true);gl.disable(gl.BLEND);window.stats[mirror?'reflet':'vue']=tri|0}
// --- le vol. Courbe en mètres, vitesse à part ; la caméra suit l'oiseau, l'oiseau se pose sur le pieu.
let G=null,GU=[];const V0=34,TA=+(Q.get('ta')||46),HOLD=10;
function route(){const w=[[3080,1640],[2850,1590],[2600,1530],[2380,1500],[2150,1520],[1920,1545],[1690,1550],[1490,1535],[1370,1512],[POST[0],POST[2]],[1250,1489],[1216,1522],[1180,1585],[1120,1720],[980,1900],[860,2080],[770,2290],[740,2500]];
 const hts=w.map(([x,z],i)=>{if(i==9)return POST[1]+.17;if(i==10)return POST[1]+1.6;let m=-99;for(let a=-60;a<=60;a+=12)for(let b=-60;b<=60;b+=12){const h=hAt(x+a,z+b);m=Math.max(m,h<LAC?LAC-6:h+(x>2450||x<1240?17:3))}if(x<2500&&x>1350)return LAC+[0,0,0,17,9,5.5,5,4.5,3.6][i];return Math.max(m+4,LAC+7)});G=w.map((p,i)=>[p[0],hts[i],p[1]]);
 const at0=x=>{const i=Math.max(0,Math.min(G.length-2,Math.floor(x))),t=x-i,g=k=>G[Math.max(0,Math.min(G.length-1,k))],a=g(i-1),b=g(i),c=g(i+1),d=g(i+2);const kn=(p,q)=>Math.pow(Math.hypot(...sub(p,q))+1e-3,.5),t0=0,t1=t0+(i?kn(a,b):kn(b,c)),t2=t1+kn(b,c),t3=t2+(i<G.length-2?kn(c,d):kn(b,c)),T=t1+(t2-t1)*t,l=(p,q,u,v)=>p.map((X,k)=>(X*(v-T)+q[k]*(T-u))/(v-u)),aa=i?a:sub(b,sub(c,b)),dd=i<G.length-2?d:add(c,sub(c,b)),A1=l(aa,b,t0,t1),A2=l(b,c,t1,t2),A3=l(c,dd,t2,t3),B1=l(A1,A2,t0,t2),B2=l(A2,A3,t1,t3);return l(B1,B2,t1,t2)};
 let L=0,p=at0(0);GU=[[0,p]];for(let x=.01;x<=G.length-1;x+=.01){const q=at0(x);if(x<9)q[1]=Math.max(q[1],POST[1]+.17+.9*ss(9,8.7,x));L+=Math.hypot(...sub(q,p));GU.push([L,q]);p=q;if(Math.abs(x-9)<.005)route.post=L}route.len=L}
function pos(u){u=Math.max(0,Math.min(route.len-.01,u));let a=0,b=GU.length-1;while(b-a>1){const m=a+b>>1;GU[m][0]>u?b=m:a=m}const t=(u-GU[a][0])/(GU[b][0]-GU[a][0]);return mix(GU[a][1],GU[b][1],t)}
const soft=(u,w)=>{let s=[0,0,0],n=0;for(let i=-6;i<=6;i++){const k=Math.exp(-i*i/12);s=add(s,pos(u+i/6*w),k);n+=k}return s.map(x=>x/n)};
// abscisse de l'oiseau : croisière, freinage en douceur sur 5 s, pause, envol
function ub(t,brake=6,go=7){const p=route.post,x=Math.max(0,(t-TA)/brake+1),y=t-TA-HOLD;if(x<=0)return p-V0*brake*.5-V0*(TA-brake-t);if(x<1)return p-V0*brake*(.5-(x-x**3+.5*x**4));if(y<=0)return p;const g=y/go;return p+(g<1?V0*go*(g**3-.5*g**4):V0*go*.5+V0*(y-go))}
let couv=0,pluie=0,neige=0,hiver=0;window.temps=(c,p,n,h)=>{couv=c;pluie=p;neige=n;hiver=h};
function setup(t,alt,force){if(!G)route();S.t=t+100;const az=-1.35;if(horAz!==az){horT=horizon(az);horAz=az}const al=alt*Math.PI/180;S.sun=norm([Math.sin(az)*Math.cos(al),Math.sin(al),Math.cos(az)*Math.cos(al)]);S.l=light(alt);{const[su,ze,hs,ha,am]=S.l,g=(ha[0]+ha[1]+ha[2])/3*.8+(hs[0]+hs[1]+hs[2])/3*.1,gr=[g*.66,g*.75,g*.84];S.l=[su.map(x=>x*(1-couv*.96)),mix(ze,gr.map(x=>x*.62),couv),mix(hs,gr,couv*.92),mix(ha,gr,couv*.92),mix(am,gr.map(x=>x*.75),couv*.7)]}S.fog=1/lerp(3600,1900,couv*.8+pluie*.2);S.lit=Math.max(ss(7,-2,alt),couv*.55)*1.6;S.stars=ss(-5,-11,alt)*(1-couv);
 const p=route.post,hold=ss(TA-7,TA-.5,t)*(1-ss(TA+HOLD+.2,TA+HOLD+11,t)),u=ub(t);
 // caméra : même route, un peu derrière ; elle s'arrête avant le pieu puis dérive lentement
 const uc=ub(t,6,8.5)-5.4+25*ss(TA+HOLD+3,TA+HOLD+14,t);let cp=soft(uc,16),ah=soft(uc+34,26),dir=norm(sub(ah,cp));
 const hc=[POST[0]+4.3,POST[1]+.62,POST[2]+2.9-.07*(t-TA)],hd=norm([1219-hc[0],LAC+7.6-hc[1],1450-hc[2]]);cp=add(cp,[0,1.25,0]);{const e=add(soft(p-5.4,16),[0,1.25,0]);cp=add(cp,sub(hc,e),hold)}dir[1]*=.5;dir=norm(mix(norm(dir),hd,hold));
 const breathe=.35;cp=add(cp,[Math.sin(t*.7)*.12*breathe,Math.sin(t*.9+1)*.16*breathe,Math.cos(t*.6)*.12*breathe]);
 const d1=norm(sub(soft(uc+20,16),soft(uc,16))),d2=norm(sub(soft(uc+60,16),soft(uc+40,16)));const turn=Math.atan2(d1[0]*d2[2]-d1[2]*d2[0],d1[0]*d2[0]+d1[2]*d2[2]);const roll=Math.max(-.10,Math.min(.10,-turn*.30))*(1-hold);dir=norm(add(dir,[0,-.03*(1-hold),0]));
 S.f=1.55;S.cam=cp;S.dir=dir;S.roll=roll;
 // volée
 const o=[];const fly=(i,pp,fw,bank,air,fold,sc,pitch,head)=>{const cy=t*(.62+.07*i)+i*2.3,burst=ss(-.35,.45,Math.sin(cy*.9)),amp=lerp(.10,.78,Math.max(burst,air));const f=t*2*Math.PI*(2.35+.13*i)+i*1.7;bird(o,pp,fw,bank,f,amp,fold,sc,pitch,head)};
 {const b=pos(u),n=pos(u+2.5),bk=pos(u-2.5);let fw=norm(sub(n,bk));const onPost=ss(TA-.25,TA+.45,t)*(1-ss(TA+HOLD-.35,TA+HOLD+.05,t)),flare=ss(TA-2.2,TA-.7,t)*(1-ss(TA-.1,TA+.5,t)),launch=ss(TA+HOLD-.2,TA+HOLD+.3,t)*(1-ss(TA+HOLD+3,TA+HOLD+5,t));
  const free=1-ss(TA-4,TA-.3,t)*(1-ss(TA+HOLD+.3,TA+HOLD+4,t));let q=add(b,[Math.sin(t*.8)*.35*free,(Math.sin(t*1.1)*.22-.1)*free+Math.sin(ss(TA-2.4,TA,t)*Math.PI)*.35,Math.cos(t*.63)*.45*free]);if(t>TA&&t<TA+HOLD)q=[...q];
  fw=norm([fw[0],fw[1]*(1-onPost)*.7,fw[2]]);if(onPost>0){const a=lerp(0,-.55,onPost);fw=norm([fw[0]*Math.cos(a)-fw[2]*Math.sin(a),fw[1],fw[0]*Math.sin(a)+fw[2]*Math.cos(a)])}
  const look=t-TA>0&&t<TA+HOLD?.75*(ss(1.8,2.1,t-TA)-ss(4.6,4.9,t-TA))-.9*(ss(6.4,6.7,t-TA)-ss(9.2,9.5,t-TA)):0;const crouch=(ss(TA+HOLD-.9,TA+HOLD-.35,t)*(1-ss(TA+HOLD-.35,TA+HOLD-.1,t)))*.05;q[1]-=crouch;S.bird=q;
  bird(o,q,fw,(-turn*.9+Math.sin(t*.8)*.12)*free,t*2*Math.PI*lerp(2.4,3.6,Math.max(flare,launch)),lerp(lerp(.12,.75,ss(-.3,.5,Math.sin(t*.55+.6))),.95,Math.max(flare,launch))*(1-onPost),onPost,1.,flare*.75+launch*.35+onPost*.18,look)}
 const F=[[3.2,-2.7,.7],[5.5,2.9,1.1],[9,-5.0,1.7],[12,4.9,.6],[17,-1.6,2.3],[22,7.4,2.6]];F.forEach((e,i)=>{const w=Math.sin(t*.42+i*1.9),uu=ub(t)+e[0]+w*1.8;let b=pos(uu),n=pos(uu+3),fw=norm(sub(n,b)),rt=norm(cross(fw,[0,1,0]));b=add(add(b,rt,e[1]+Math.sin(t*.5+i*2.2)*.9),[0,1,0],e[2]+Math.sin(t*.7+i)*.5);
  const k=ss(TA-8+i*.25,TA-2.5+i*.25,t)*(1-ss(TA+HOLD-1,TA+HOLD+6+i*.3,t));let bank=-turn*.8-Math.cos(t*.5+i*2.2)*.14;if(k>0){const a=-t*.34-i*.42,R=36+i*4,cx=1235,cz=1470,q=[cx+Math.cos(a)*R,LAC+22+i*1.5+3*Math.sin(t*.3+i),cz+Math.sin(a)*R];b=mix(b,q,k);fw=norm(mix(fw,[Math.sin(a),0,-Math.cos(a)],k));bank=lerp(bank,-.38,k)}fly(i+1,b,fw,bank,0,0,.94+.03*(i%3),0,0)});
 gl.bindBuffer(gl.ARRAY_BUFFER,birdB);gl.bufferData(gl.ARRAY_BUFFER,new Float32Array(o),gl.DYNAMIC_DRAW);S.birdN=o.length/10}
// pluie et neige : un nuage de points attaché au monde, qui se replie autour de la caméra
const FL=(()=>{const n=7000,a=new Float32Array(n*2*5);let s=7;const r=()=>(s=(s*16807)%2147483647)/2147483647;for(let i=0;i<n;i++){const v=[r(),r(),r(),r()];for(let k=0;k<2;k++)a.set([...v,k],(i*2+k)*5)}return{b:buf(a),n}})();
const flP=(()=>{const p=gl.createProgram();[[gl.VERTEX_SHADER,`precision highp float;attribute vec4 pos;attribute float e;uniform mat4 vp;uniform vec3 cam;uniform float t,ph,rain;varying float a;void main(){vec3 B=mix(vec3(22.,14.,22.),vec3(26.,18.,26.),rain);vec3 v=mix(vec3(.55,-1.05,.25),vec3(1.4,-10.,.5),rain);v.xz*=.7+.6*pos.w;v.y*=.75+.5*pos.w;vec3 p=pos.xyz*B+v*t;p.x+=(1.-rain)*sin(t*1.1+pos.w*40.)*.25;p.z+=(1.-rain)*cos(t*.9+pos.w*60.)*.25;p=mod(p-cam,B)-B*.5+cam;float d=distance(p,cam);p-=v*e*.030*rain;gl_Position=vp*vec4(p,1.);gl_PointSize=clamp(ph*(.016+.020*pos.w)/gl_Position.w,1.,ph*.03);a=smoothstep(.8,2.6,d)*smoothstep(11.,6.,d)*mix(.85,.20,rain);}`],[gl.FRAGMENT_SHADER,`precision highp float;varying float a;uniform float rain;uniform vec3 k;void main(){float r=length(gl_PointCoord-.5)*2.;float c=rain>.5?1.:smoothstep(1.,.35,r);gl_FragColor=vec4(k,1.)*c*a;}`]].forEach(([k,s])=>{const o=gl.createShader(k);gl.shaderSource(o,s);gl.compileShader(o);if(!gl.getShaderParameter(o,gl.COMPILE_STATUS))console.log(gl.getShaderInfoLog(o));gl.attachShader(p,o)});gl.linkProgram(p);return p})();
function flocons(vp,t){gl.useProgram(flP);const u=n=>gl.getUniformLocation(flP,n);gl.uniformMatrix4fv(u('vp'),false,vp);gl.uniform3fv(u('cam'),S.cam);gl.uniform1f(u('t'),t+50);gl.uniform1f(u('ph'),H*.5*S.f);gl.uniform1f(u('rain'),pluie>0?1:0);const g=Math.pow(Math.min(1,(S.l[4][0]+S.l[4][1]+S.l[4][2])/3*1.6+.05),1/2.2);gl.uniform3f(u('k'),g*.95,g*.98,g);gl.enable(gl.DEPTH_TEST);gl.depthMask(false);gl.enable(gl.BLEND);gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);gl.bindBuffer(gl.ARRAY_BUFFER,FL.b);
 let l=gl.getAttribLocation(flP,'pos');gl.enableVertexAttribArray(l);gl.vertexAttribPointer(l,4,gl.FLOAT,false,20,0);const m=gl.getAttribLocation(flP,'e');gl.enableVertexAttribArray(m);gl.vertexAttribPointer(m,1,gl.FLOAT,false,20,16);if(pluie>0)gl.drawArrays(gl.LINES,0,Math.floor(FL.n*pluie)*2);else gl.drawArrays(gl.POINTS,0,Math.floor(FL.n*2*neige*.7));off();gl.depthMask(true)}
window.frame=(t,alt,cam,dir)=>{setup(t,alt);if(cam){S.cam=cam;S.dir=norm(dir);S.roll=0}const pr=persp(S.f,W/H,.8,7000);S.wy=S.cam[1]>150?LAC:0;const vp=mul(pr,look(S.cam,S.dir,S.roll));
 const y=S.wy,mc=[S.cam[0],2*y-S.cam[1],S.cam[2]],mir=new Float32Array([1,0,0,0,0,-1,0,0,0,0,1,0,0,2*y,0,1]),mvp=mul(vp,mir);
 gl.bindFramebuffer(gl.FRAMEBUFFER,refl.f);gl.viewport(0,0,refl.w,refl.h);const sc=S.cam;draw({cam:mc,vp:mvp,clip:y-.15,h:refl.h},true);
 gl.bindFramebuffer(gl.FRAMEBUFFER,null);gl.viewport(0,0,W,H);draw({cam:S.cam,vp,clip:-999,h:H},false);if(pluie||neige)flocons(vp,t);
 gl.disable(gl.DEPTH_TEST);gl.enable(gl.BLEND);gl.blendFunc(gl.ZERO,gl.SRC_COLOR);gl.useProgram(blit);gl.bindBuffer(gl.ARRAY_BUFFER,quad);const l=gl.getAttribLocation(blit,'pos');gl.enableVertexAttribArray(l);gl.vertexAttribPointer(l,2,gl.FLOAT,false,0,0);gl.drawArrays(gl.TRIANGLES,0,3);off();gl.finish();window.temps0=performance.now();return{cam:S.cam.map(x=>+x.toFixed(3)),dir:S.dir.map(x=>+x.toFixed(4)),roll:+S.roll.toFixed(3),oiseau:S.bird.map(x=>+x.toFixed(2)),err:gl.getError(),...window.stats}};
init();

window.traj=(a,b,d)=>{const o=[];for(let t=a;t<b;t+=d){setup(t,5);const r=norm(cross(S.dir,[0,1,0])),u=cross(r,S.dir),q=sub(S.bird,S.cam),z=dot(q,S.dir);o.push([t,...S.cam,...S.dir,S.roll,dot(q,r)/z*S.f*H/W,dot(q,u)/z*S.f,z,S.cam[1]-Math.max(LAC,hAt(S.cam[0],S.cam[2]))])}return o};
