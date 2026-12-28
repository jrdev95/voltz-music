// Equalizador de 10 bandas, escuro e claro lado a lado. ?theme=glass|nothing|m3
const T=new URLSearchParams(location.search).get('theme')||'glass',N=T==='nothing';
const F=['31','62','125','250','500','1k','2k','4k','8k','16k'],V=[7,6,4,1.5,0,-1.5,-1,.5,2,3],SEL=1,W=360,H=300,st=W/10;
const I=(n,f=0,s=24)=>`<span class="material-symbols-${N?'sharp':'rounded'} i" style="font-size:${s}px;font-variation-settings:'FILL' ${f},'wght' ${N?300:500},'opsz' 24">${n}</span>`;
const X=i=>st*(i+.5),Y=v=>H/2-v/12*(H/2-14),db=v=>(v>0?'+':v<0?'−':'')+Math.abs(v).toFixed(1).replace('.',',');
function graph(id){let o='';
 if(T==='glass'){const p=V.map((v,i)=>[X(i),Y(v)]);let d=`M-12 ${p[0][1]}L${p[0]}`;for(let i=0;i<9;i++){const a=p[i-1]||p[i],b=p[i],c=p[i+1],e=p[i+2]||c;d+=`C${b[0]+(c[0]-a[0])/6} ${b[1]+(c[1]-a[1])/6} ${c[0]-(e[0]-b[0])/6} ${c[1]-(e[1]-b[1])/6} ${c}`}d+=`L${W+12} ${p[9][1]}`;
  o+=`<defs><linearGradient id="a${id}" x1="0" x2="1"><stop offset="0" stop-color="#f0714a"/><stop offset=".45" stop-color="#ffc48f"/><stop offset="1" stop-color="#4fc3cb"/></linearGradient><linearGradient id="m${id}" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".6"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient><mask id="k${id}" maskUnits="userSpaceOnUse" x="-12" y="0" width="${W+24}" height="${H}"><rect x="-12" width="${W+24}" height="${H}" fill="url(#m${id})"/></mask></defs><path d="${d}V${H}H-12Z" fill="url(#a${id})" mask="url(#k${id})"/><path d="M-12 ${H/2}H${W+12}" class="z"/>`;
  V.forEach((v,i)=>{o+=`<rect x="${X(i)-3}" y="6" width="6" height="${H-12}" rx="3" class="tr"/>`});
  o+=`<path d="${d}" fill="none" stroke="url(#a${id})" stroke-width="4"/>`;
  V.forEach((v,i)=>{const s=i===SEL;o+=`<rect x="${X(i)-(s?15:13)}" y="${Y(v)-(s?11:9)}" width="${s?30:26}" height="${s?22:18}" rx="${s?11:9}" class="kn"/>`})}
 if(N){const R=25,h=H/R;V.forEach((v,i)=>{const c=12-Math.round(v);for(let r=0;r<R;r++){const lit=v>=0?r>=c&&r<=12:r<=c&&r>=12,k=r===c;for(let q=0;q<3;q++)o+=`<rect x="${X(i)-12.5+q*8.6}" y="${(r*h+1.2).toFixed(2)}" width="7" height="${(h-2.6).toFixed(2)}" class="${k?'kn':lit?'on':r===12?'z':'tr'}"/>`}})}
 if(T==='m3')V.forEach((v,i)=>{const s=i===SEL,y=Y(v),m=H/2,w=24,x=X(i)-w/2,up=v>=0;o+=`<rect x="${x}" y="0" width="${w}" height="${Math.max(0,y-8)}" rx="9" class="tr"/><rect x="${x}" y="${y+8}" width="${w}" height="${Math.max(0,H-y-8)}" rx="9" class="tr"/>`;
  if(Math.abs(y-m)>16){const a=up?y+8:m,b=up?m:y-8;o+=`<rect x="${x}" y="${a}" width="${w}" height="${b-a}" rx="${Math.min(7,(b-a)/2)}" class="${s?'sel':'on'}"/>`}
  o+=`<rect x="${X(i)-16}" y="${y-3}" width="32" height="6" rx="3" class="${s?'sel':'on'}"/>`});
 return `<svg class="gr" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}">${o}</svg>`}
const page=m=>`<div class="${T} ${m}"><section class="phone"><div class="screen eq"><div class="glow"></div>
 <div class="e-h"><span class="e-b g">${I('arrow_back')}</span><h1>Equalizador</h1><i class="e-sw on"></i></div>
 <div class="e-t g"><span class="on">Gráfico</span><span>Paramétrico</span><span>Dinâmica</span></div>
 <div class="e-v"><div><small>${F[SEL]} Hz</small><b>${db(V[SEL])}<i>dB</i></b></div><div class="e-d">${I('headphones',0,20)}<span>Fones Bluetooth</span>${I('expand_more',0,20)}</div></div>
 <div class="e-g g">${graph(m)}<div class="e-f">${F.map((f,i)=>`<span class="${i===SEL?'on':''}">${f}</span>`).join('')}</div></div>
 <div class="e-p"><span class="g on">Deep Bass</span><span class="g">Flat</span><span class="g">Rock</span><span class="g">Jazz</span><span class="g">Vocal</span></div>
 <div class="e-r g"><div class="e-a"><p>Pré-amplificação</p><em>−7,0 dB</em></div><div class="e-s"><i></i><b></b></div></div>
 <div class="e-r e-l g"><div><p>Limiter</p><small>Evita distorção nos picos</small></div><i class="e-sw on"></i></div>
 <div class="status"><span>21:30</span><b></b><span>${I('wifi',1,16)}${I('signal_cellular_alt',1,16)}${I('battery_5_bar',1,16)}</span></div></div></section></div>`;
document.body.className='dark';stage.innerHTML=page('dark')+page('light');
