// Telas do Galaxy Watch 7, desenhadas em 240 x 240 dp. ?theme=glass|nothing|m3
const T=new URLSearchParams(location.search).get('theme')||'glass';document.body.className=T;
const I=(n,f=0,s=24)=>`<span class="material-symbols-${T==='nothing'?'sharp':'rounded'} i" style="font-size:${s}px;font-variation-settings:'FILL' ${f},'wght' ${T==='nothing'?300:500},'opsz' 24">${n}</span>`;
const blob=(n,a)=>{let p=[];for(let i=0;i<360;i++){const t=i*Math.PI/180,r=.5*(1-a+a*Math.cos(n*t));p.push(`${((.5+r*Math.cos(t))*100).toFixed(2)}% ${((.5+r*Math.sin(t))*100).toFixed(2)}%`)}return `clip-path:polygon(${p.join()})`};
const P=.46,pt=(r,a)=>`${(120+r*Math.sin(a)).toFixed(2)} ${(120-r*Math.cos(a)).toFixed(2)}`,TAU=Math.PI*2;
const arc=(r,a,b,w=0,n=0)=>{let d='';for(let i=0;i<=160;i++){const t=a+(b-a)*i/160;d+=(i?'L':'M')+pt(r+w*Math.sin(n*t),t)}return d};
let ring='';
if(T==='glass')ring=`<path d="${arc(46,0,TAU)}" class="tr"/><path d="${arc(46,0,TAU*P)}" class="on"/><circle cx="${pt(46,TAU*P).split(' ')[0]}" cy="${pt(46,TAU*P).split(' ')[1]}" r="5" class="kn"/>`;
if(T==='m3')ring=`<path d="${arc(47,TAU*P+.17,TAU-.17)}" class="tr"/><path d="${arc(47,0,TAU*P,2,14)}" class="on"/>`;
if(T==='nothing'){const n=100,E=[.25,.45,.5,.55,.9,.95,.5,.55,.6,.95,1,.7,.35,.15];for(let i=0;i<n;i++){const t=i/(n-1)*(E.length-1),k=Math.min(t|0,E.length-2),e=E[k]+(E[k+1]-E[k])*(t-k),z=Math.abs(Math.sin(i*12.9898)*43758.5453)%1,h=3+15*e*(.5+.5*z),a=TAU*i/n;ring+=`<path d="M${pt(117,a)}L${pt(117-h,a)}" class="${i/n<P?'on':'tr'}"/>`}}
const dots=n=>`<div class="dots">${[0,1,2].map(i=>`<i class="${i===n?'on':''}"></i>`).join('')}</div>`;
const time='<time>21:30</time>';
const w=(n,c,h)=>`<figure><div class="watch"><b></b><b></b><div class="scr ${c}">${h}</div></div><figcaption>${n}</figcaption></figure>`;
const art=T==='m3'?`style="${blob(12,.02)}"`:'';
const li=(n,t,s,c='')=>`<div class="li ${c}"><img src="${C[n]}"><div><p>${t}</p><small>${s}</small></div></div>`;
stage.innerHTML=
 w('Capa','s1',`<img class="art" src="${C[0]}" ${art}><div class="sh" ${art}></div>${time}<div class="tt"><p>Maré alta</p><small>Lia Ventura</small></div>${dots(0)}`)
+w('Controles','s2',`<div class="bg" style="background-image:url('${C[0]}')"></div>${time}<div class="tt"><p>Maré alta</p><small>Lia Ventura</small></div><svg viewBox="0 0 240 240">${ring}</svg><button class="pv">${I('skip_previous',1,30)}</button><button class="pl">${I('pause',1,38)}</button><button class="nx">${I('skip_next',1,30)}</button><button class="b1">${I('headphones',0,22)}</button><button class="b2">${I('queue_music',0,24)}</button><button class="b3">${I('download_done',0,22)}</button>${dots(1)}`)
+w('Início','s3',`<div class="bg" style="background-image:url('${C[2]}')"></div><div class="top"><div><button>${I('search',0,22)}</button><small>Buscar</small></div><div><button class="hi">${I('library_music',1,22)}</button><small>Biblioteca</small></div></div>${li(1,'Quintal','Os Vizinhos','a')}${li(2,'Prédio azul','Noa Prado','b')}${li(3,'Meio-dia','Trio Alameda','c')}`)
+w('Saída de áudio','s4',`<div class="bg" style="background-image:url('${C[0]}')"></div><div class="hd">${I('headphones',1,20)}<p>Fones Bluetooth</p><small>Volume 60%</small></div><div class="vol"><button>${I('remove',0,26)}</button><button>${I('add',0,26)}</button></div><div class="lv">${Array.from({length:20},(_,i)=>`<i class="${i<12?'on':''}"></i>`).join('')}</div><div class="op a on">${I('smartphone',0,20)}<p>Pelo telefone</p></div><div class="op b">${I('watch',0,20)}<p>Neste relógio</p></div>`);
