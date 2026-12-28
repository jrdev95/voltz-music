const q=new URLSearchParams(location.search),T=q.get('theme')||'glass',M=q.get('mode')||'dark';
document.body.className=T+' '+M;
const S=[['Maré alta','Lia Ventura','4:52'],['Quintal','Os Vizinhos','3:27'],['Prédio azul','Noa Prado','5:08'],['Meio-dia','Trio Alameda','4:15'],['Papel de seda','Caio Mirim','3:49']];
const F=['FLAC 24/96','FLAC 16/44','ALAC 24/48','FLAC 16/44','OPUS 160'];
const fam=T==='nothing'?'material-symbols-sharp':'material-symbols-rounded';
const I=(n,f=0,s=24)=>`<span class="${fam} i" style="font-size:${s}px;font-variation-settings:'FILL' ${f},'wght' ${T==='nothing'?300:T==='m3'?500:400},'opsz' 24">${n}</span>`;
const img=(n,c='')=>`<img class="art ${c}" src="${C[n]}">`;
const status=`<div class="status"><span>21:30</span><b></b><span>${I('wifi',1,16)}${I('signal_cellular_alt',1,16)}${I('battery_5_bar',1,16)}</span></div>`;
const blob=(n,a,id)=>{let p=[];for(let i=0;i<360;i++){const t=i*Math.PI/180,r=.5*(1-a+a*Math.cos(n*t))/1;p.push(`${((.5+r*Math.cos(t))*100).toFixed(2)}% ${((.5+r*Math.sin(t))*100).toFixed(2)}%`)}return `clip-path:polygon(${p.join()})`};
const phone=(c,h)=>`<section class="phone"><div class="screen ${c}">${h}${status}</div></section>`;
let lib,pl;

if(T==='glass'){
 const amb='<div class="glow"></div>';
 lib=phone('lib',`${amb}<div class="body"><header><h1>Biblioteca</h1><button class="g rnd">${I('search')}</button></header>
 <div class="g seg4"><span class="on">Músicas</span><span>Álbuns</span><span>Artistas</span><span>Pastas</span></div>
 <h2>Adicionadas há pouco</h2><div class="row">${[1,2,3].map(n=>`<div>${img(n)}<div class="g cap"><p>${S[n][0]}</p><small>${S[n][1]}</small></div></div>`).join('')}</div>
 <div class="list">${[0,4,2,3,1].map((n,k)=>`<div class="li ${k?'':'now g'}">${img(n)}<div><p>${S[n][0]}</p><small>${S[n][1]}</small></div><em>${k?S[n][2]:I('graphic_eq',1,24)}</em></div>`).join('')}</div></div>
 <div class="g mini">${img(0)}<div><p>Maré alta</p><small>Lia Ventura</small></div>${I('pause',1,30)}${I('skip_next',1,30)}</div>
 <nav class="g">${[['home','Início'],['library_music','Biblioteca'],['search','Buscar'],['tune','Ajustes']].map((x,k)=>`<span class="${k==1?'on':''}">${I(x[0],k==1)}<small>${x[1]}</small></span>`).join('')}</nav>`);
}
if(T==='nothing'){
 // envelope ilustrativo: intro, versos, refroes e final; colunas de blocos
 const spec=(W,H,n,m)=>{const st=W/n,b=H/m,E=[.25,.45,.5,.55,.9,.95,.5,.55,.6,.95,1,.7,.35,.15];let o='';for(let i=0;i<n;i++){const t=i/(n-1)*(E.length-1),k=Math.min(t|0,E.length-2),e=E[k]+(E[k+1]-E[k])*(t-k),z=Math.abs(Math.sin(i*12.9898)*43758.5453)%1,h=Math.max(1,Math.round(m*e*(.5+.5*z))),p=i/n;for(let j=0;j<h;j++)o+=`<rect x="${(i*st).toFixed(2)}" y="${(H-(j+1)*b+1).toFixed(2)}" width="${(st-1.6).toFixed(2)}" height="${(b-1.6).toFixed(2)}" class="${p<.459?'a':''}"/>`}return `<svg class="spec" width="${W}" height="${H}">${o}</svg>`};
 lib=phone('lib',`<div class="body"><header><span class="m">Biblioteca</span>${I('search')}</header>
 <div class="big">1284</div><div class="tabs m"><b>Músicas</b><span>Álbuns</span><span>Artistas</span><span>Pastas</span></div>
 <div class="list">${[0,1,2,3,4].map(n=>`<div class="li ${n?"":"now"}">${img(n)}<div><p>${S[n][0]}</p><small class="m">${S[n][1]}</small></div><em class="m">${S[n][2]}</em></div>`).join('')}</div></div>
 <div class="mini">${spec(346,20,58,4)}<div class="mr"><div><p>Maré alta</p><small class="m">Lia Ventura</small></div>${I('pause',1,28)}${I('skip_next',1,28)}</div></div>
 <nav class="m"><span>Início</span><b>Biblioteca</b><span>Buscar</span><span>Ajustes</span></nav>`);
 pl=phone('player',`<div class="body"><header>${I('keyboard_arrow_down',0,28)}${I('more_horiz')}</header>
 ${img(0,"cover")}
 <div class="tt"><div class="big">2:14</div><div class="m meta"><span>FLAC</span><span>24 bits</span><span>96 kHz</span></div></div>
 <div class="ti"><div><h1>Maré alta</h1><p class="m">Lia Ventura</p></div>${I('favorite',1)}</div>
 <p class="ly">a cidade apaga e o mar responde</p>${spec(364,60,61,10)}
 <div class="ctl">${I('shuffle')}<button>${I('skip_previous',1,30)}</button><button class="play">${I('pause',1,38)}</button><button>${I('skip_next',1,30)}</button>${I('repeat')}</div>
 <div class="ft m"><span>Letra</span><span>Equalizador</span><span>Fila</span></div></div>`);
}
if(T==='m3'){
 const W=364,e=W*.46;let d='M4 16';for(let x=4;x<=e-8;x++)d+=`L${x} ${(16+4*Math.sin((x-4)*Math.PI/20)).toFixed(2)}`;
 const wv=`<svg class="wv" width="${W}" height="32"><path d="${d}" class="a"/><rect x="${e}" y="0" width="5" height="32" rx="2.5" class="h"/><path d="M${e+16} 16H${W-4}" class="b"/><circle cx="${W-4}" cy="16" r="2" class="c"/></svg>`;
 lib=phone('lib',`<div class="body"><header><h1>Biblioteca</h1><button class="sq">${I('search')}</button></header>
 <div class="grp"><span class="on">${I('check',0,20)}Músicas</span><span>Álbuns</span><span>Artistas</span><span>Pastas</span></div>
 <div class="car"><div class="c1">${img(2)}<div><p>Prédio azul</p><small>Noa Prado</small></div></div><div class="c2">${img(3)}</div><div class="c3">${img(1)}</div></div>
 <div class="act"><p>1.284 músicas</p><button class="sh">${I('shuffle',0,22)}Aleatório</button><button class="pl">${I('play_arrow',1,28)}</button></div>
 <div class="list">${[0,1,4,3].map((n,k)=>`<div class="li ${k?'':'now'}"><img class="art" src="${C[n]}" style="${k?'':blob(9,.035)}"><div><p>${S[n][0]}</p><small>${S[n][1]}</small></div><em>${k?S[n][2]:I('graphic_eq',1)}</em></div>`).join('')}</div></div>
 <div class="mini">${img(0)}<div><p>Maré alta</p><small>Lia Ventura</small></div><button>${I('pause',1,28)}</button><span class="nx">${I('skip_next',1,28)}</span></div>
 <nav>${[['home','Início'],['library_music','Biblioteca'],['search','Buscar'],['settings','Ajustes']].map((x,k)=>`<span class="${k==1?'on':''}"><i>${I(x[0],k==1)}</i><small>${x[1]}</small></span>`).join('')}</nav>`);
 pl=phone('player',`<div class="body"><header><button class="sq">${I('keyboard_arrow_down',0,28)}</button><button class="sq">${I('more_vert')}</button></header>
 <div class="cookie"><img src="${C[0]}" style="${blob(12,.024)}"><div class="stk" style="${blob(8,.05)}"><b>FLAC</b><span>24/96</span></div></div>
 <div class="ti"><div><h1>Maré alta</h1><p>Lia Ventura</p></div><button class="fav" style="${blob(4,.07)}">${I('favorite',1,30)}</button></div>
 <p class="ly">a cidade apaga e o mar responde</p>
 ${wv}<div class="tm"><span>2:14</span><span>4:52</span></div>
 <div class="ctl"><button>${I('skip_previous',1,38)}</button><button class="play">${I('pause',1,54)}</button><button>${I('skip_next',1,38)}</button></div>
 <div class="tb"><span class="on">${I('shuffle')}</span><span>${I('repeat')}</span><span class="on w">${I('lyrics',1)}Letra</span><span>${I('equalizer')}</span><span>${I('queue_music')}</span></div></div>`);
}
// ---------- player HyperOS ----------
if(T==='glass'){
 const hd=`<div class="xh">${I('keyboard_arrow_down',0,30)}${I('more_horiz',0,26)}</div>`;
 const tt=`<div class="xt"><div><h1>Maré alta</h1><p>Lia Ventura</p></div>${I('favorite',1,30)}</div>`;
 const pr=`<div class="xp"><i></i><b class="g"></b></div><div class="xm"><span>2:14</span><span>FLAC 24/96</span><span>4:52</span></div>`;
 const ct=c=>`<div class="xc">${I('shuffle',0,24)}${I('skip_previous',1,42)}<button class="${c}">${I('pause',1,46)}</button>${I('skip_next',1,42)}${I('repeat',0,24)}</div>`;
 const ic=`${I('lyrics',0,25)}${I('equalizer',0,25)}${I('headphones',0,25)}${I('queue_music',0,25)}`;
 pl=phone('x xab',`<div class="glow"></div><img class="top" src="${C[0]}">${hd}${tt}${pr}<div class="xc lq">${[["shuffle",0,26,'s'],['skip_previous',1,34,'m'],['pause',1,48,'l'],['skip_next',1,34,'m'],["repeat",0,26,'s']].map(b=>`<button class="${b[3]==="s"?"":"g "}${b[3]}">${I(b[0],b[1],b[2])}</button>`).join('')}</div><div class="g xd">${ic}</div>`);
 // comparativo das alternativas: ?theme=glass&view=opcoes
 if(q.get('view')==='opcoes'){document.body.classList.add('op');
 const L=['guardei teu nome na janela','o vento leva devagar','a cidade apaga e o mar responde','fica mais um pouco','até a maré baixar'];
 const fig=(n,c,h)=>`<figure>${phone('x '+c,h)}<figcaption>${n}</figcaption></figure>`;
 pl=fig('A. Capa imersiva','xa',`<img class="full" src="${C[0]}"><div class="fade"></div>${hd}${tt}${pr}${ct('g xg')}<div class="xi">${ic}</div>`)
  +fig('B. Capa flutuante','xb',`<div class="glow"></div>${hd}<img class="cov" src="${C[0]}">${tt}${pr}${ct('xs')}<div class="g xd">${ic}</div>`);
 lib=fig('C. Letra em foco','xc3',`<div class="glow"></div><div class="xl"><img src="${C[0]}"><div><h1>Maré alta</h1><p>Lia Ventura</p></div>${I('favorite',1,28)}</div>
  <div class="ls">${L.map((l,i)=>`<p class="${i==2?'on':i<2?'pa':''}">${l}</p>`).join('')}</div><div class="g xq">${pr}${ct('xs')}</div>`);
 }
}
stage.innerHTML=pl+lib;
// ---------- refracao nas bordas do vidro (mapa de deslocamento por peca) ----------
if(T==='glass'){
 const defs=document.createElementNS('http://www.w3.org/2000/svg','svg');defs.setAttribute('width',0);defs.setAttribute('height',0);defs.style.position='absolute';let f='';
 const els=[...document.querySelectorAll('.g:not(.xp .g)')];
 els.forEach((el,k)=>{const w=el.offsetWidth,h=el.offsetHeight,r=Math.min(parseFloat(getComputedStyle(el).borderTopLeftRadius)||0,w/2,h/2),bz=Math.min(22,h*.42),c=document.createElement('canvas');c.width=w;c.height=h;const x=c.getContext('2d'),m=x.createImageData(w,h);
  for(let j=0;j<h;j++)for(let i=0;i<w;i++){const px=i+.5-w/2,py=j+.5-h/2,qx=Math.abs(px)-w/2+r,qy=Math.abs(py)-h/2+r,o=Math.hypot(Math.max(qx,0),Math.max(qy,0)),d=-(o+Math.min(Math.max(qx,qy),0)-r);
   let nx=0,ny=0;if(qx>0&&qy>0){nx=qx/o;ny=qy/o}else if(qx>qy)nx=1;else ny=1;nx*=Math.sign(px);ny*=Math.sign(py);
   const t=Math.pow(Math.max(0,1-Math.max(d,0)/bz),2.2),z=(j*w+i)*4;m.data[z]=127.5-127*nx*t;m.data[z+1]=127.5-127*ny*t;m.data[z+2]=128;m.data[z+3]=255}
  x.putImageData(m,0,0);
  f+=`<filter id="l${k}" x="0" y="0" width="${w}" height="${h}" filterUnits="userSpaceOnUse" color-interpolation-filters="sRGB"><feImage href="${c.toDataURL()}" x="0" y="0" width="${w}" height="${h}" result="m" preserveAspectRatio="none"/><feDisplacementMap in="SourceGraphic" in2="m" scale="${Math.min(90,h*.9)}" xChannelSelector="R" yChannelSelector="G"/></filter>`;
  const b=getComputedStyle(el).getPropertyValue('--b').trim();el.style.backdropFilter=`blur(${b}) url(#l${k}) saturate(1.5)`});
 defs.innerHTML=f;document.body.append(defs);
}
