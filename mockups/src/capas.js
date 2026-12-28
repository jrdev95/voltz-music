// ---------- capas originais (SVG) ----------
const wave=(y,a,l,c)=>{let d=`M0 ${y}`;for(let x=0;x<=400;x+=8)d+=`L${x} ${(y+a*Math.sin(x/l)).toFixed(1)}`;return `<path d="${d}V400H0Z" fill="${c}"/>`};
const svg=b=>`data:image/svg+xml,`+encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" width="800" height="800" viewBox="0 0 400 400">${b}</svg>`);
const C=[
 svg(`<rect width="400" height="400" fill="#123c46"/><circle cx="236" cy="172" r="112" fill="#f0714a"/><circle cx="236" cy="172" r="78" fill="#f79a6b"/><circle cx="236" cy="172" r="42" fill="#ffd2a6"/>`+wave(214,13,42,'#1f6a70')+wave(252,15,55,'#17525c')+wave(296,13,38,'#0e3640')+wave(342,11,48,'#082229')),
 svg(`<rect width="400" height="400" fill="#e9dcc3"/>`+[180,140,100,60].map((r,i)=>`<circle cx="0" cy="400" r="${r*2}" fill="${['#2d4a3e','#c9552f','#e9b44c','#e9dcc3'][i]}"/>`).join('')),
 svg(`<rect width="400" height="400" fill="#2b2d5b"/>`+[0,1,2,3,4].map(i=>`<rect x="${40+i*68}" y="${60+i*34}" width="44" height="${280-i*50}" rx="22" fill="${['#9db4f0','#f2c6d2','#f0714a','#f7e3b0','#7fc4b4'][i]}"/>`).join('')),
 svg(`<rect width="400" height="400" fill="#c8d8c4"/><circle cx="150" cy="200" r="110" fill="#2f6b4f"/><circle cx="250" cy="200" r="110" fill="#f3efe2"/><path d="M200 102a110 110 0 0 1 0 196a110 110 0 0 1 0-196" fill="#e2a33b"/>`),
 svg(`<rect width="400" height="400" fill="#8c2f39"/><path d="M0 0H200V200Z" fill="#f2d0a4"/><path d="M400 400H200V200Z" fill="#f2d0a4"/><path d="M400 0V200H200Z" fill="#c85a54"/><path d="M0 400V200H200Z" fill="#4a1a26"/>`),
];
