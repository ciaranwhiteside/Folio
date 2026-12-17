// Standalone field guide. Run node brand/tools/brand.cjs from the project root.
const fs=require('fs'), {colors,space}=require('../tokens.json')
const data=(name,type='image/svg+xml')=>'data:'+type+';base64,'+fs.readFileSync('brand/'+name).toString('base64')
const svg=name=>data(name+'.svg')
function luminance(hex){
 return hex.slice(1).match(/../g).map(n=>parseInt(n,16)/255).map(v=>v<=.04045?v/12.92:((v+.055)/1.055)**2.4).reduce((s,v,i)=>s+v*[.2126,.7152,.0722][i],0)
}
function contrast(a,b){
 const l=[a,b].map(k=>luminance(colors[k])).sort((x,y)=>x-y)
 const ratio=(l[1]+.05)/(l[0]+.05)
 if(ratio<4.5)throw Error(a)
 return '<div style="background:var(--'+b+');color:var(--'+a+')">'+a+' on '+b+' <b>'+ratio.toFixed(2)+' ∶ 1</b></div>'
}
const logo='<img class="logo" alt="Folio" src="'+svg('signature')+'">'
const reverse='<img class="logo" alt="Folio" src="'+svg('reverse')+'">'
const section=(n,title)=>'<section><small>0'+n+' &nbsp; / &nbsp; '+title+'</small>'
const html=`<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Folio • Field Atlas</title>
<style>
@font-face{font-family:Fraunces;src:url(${data('fonts/fraunces.ttf','font/ttf')});font-weight:100 900}
@font-face{font-family:DM;src:url(${data('fonts/dmsans.ttf','font/ttf')});font-weight:100 1000}
:root{${Object.entries(colors).map(([k,v])=>'--'+k+':'+v+';').join('')}--display:Fraunces,serif;--font:DM,sans-serif;--heavy:650;--normal:400;--line:color-mix(in srgb,var(--neutral) 26%,transparent);--radius:24px}
*{box-sizing:border-box}body{margin:0;background:var(--paper);color:var(--ink);font:var(--normal) 17px/1.55 var(--font)}.wrap{max-width:1180px;margin:auto;padding:0 40px}
aside,.dark{background:var(--pine);color:var(--paper)}aside{font-size:13px;letter-spacing:.035em}
.flex,small,.ratio div,footer{display:flex;align-items:center;justify-content:space-between;gap:16px}
aside .flex{padding-block:14px}header,footer{padding:32px 0;font-size:14px}.logo{width:116px;max-width:100%}
.hero{background:linear-gradient(90deg,var(--night),transparent 79%),url(${svg('atlas')}) center/cover;padding:78px 6%;color:var(--paper);border-radius:var(--radius);display:flex;align-items:start;flex-direction:column}
h1,h2,h3,.display{font:var(--heavy) clamp(34px,4.4vw,60px)/1.03 var(--display);letter-spacing:-.035em;margin:0;font-variation-settings:'SOFT' 45,'WONK' 1}
h1{font-size:clamp(84px,10vw,124px);margin:24px 0 0}h3{font-size:27px}h2{margin-bottom:28px}.hero p{max-width:380px;font-size:20px}
small,.caps{font-size:12px;letter-spacing:.16em;font-weight:700;text-transform:uppercase}small:after{content:"";height:1px;background:var(--line);flex:1}small{margin-bottom:38px}section{padding-top:86px}
.duo,.tri,.swatches{display:grid;gap:22px;grid-template-columns:repeat(2,minmax(0,1fr));margin:24px 0}.tri{grid-template-columns:repeat(3,1fr)}
.box,.tile,.ratio{border-radius:var(--radius);border:1px solid var(--line);padding:30px}.tile{height:230px;display:grid;place-items:center}.tile img{width:212px}
.row{display:flex;flex-wrap:wrap;align-items:center;gap:16px;margin-block:20px}.swatches{grid-template-columns:repeat(5,1fr);gap:14px}.chip{height:96px;border:1px solid var(--line);border-radius:16px;margin-bottom:10px}.swatches b{text-transform:capitalize;display:block}
.bar{height:20px;border-radius:20px;overflow:hidden;display:flex;border:1px solid var(--line)}.hero .bar{width:168px;height:9px}.ratio{padding:0;overflow:hidden}.ratio div{padding:12px 20px}
li{margin:10px 0}.sample{border-top:1px solid var(--line);padding:20px 0}.muted,em{color:var(--neutral);font-style:normal}.example,input{display:inline-block;padding:13px 22px;border-radius:32px;background:var(--primary);color:var(--paper);font-weight:650;border:0}
.light,input{background:var(--mint);color:var(--ink)}.warm{background:var(--sun);color:var(--ink)}.disabled{background:var(--line);color:var(--neutral)}
input{display:block;width:100%;margin:10px 0;font:inherit}.tag{font-size:14px;padding:5px 14px;border-radius:15px}.card{background:linear-gradient(90deg,var(--night), transparent),url(${svg('atlas')}) center/cover;display:flex;flex-direction:column;justify-content:center;align-items:start;gap:18px}
.ruler{display:grid;grid-template-columns:repeat(12,1fr);gap:2%;height:68px;margin-top:18px}.ruler i{background:var(--mint);border-top:3px solid var(--primary)}.scale{width:82px;font-size:14px}.scale div{height:12px;background:var(--primary);margin-bottom:10px}
strong{color:var(--primary)}.tri p{min-height:54px}.promo{padding:10%;display:flex;align-items:start;flex-direction:column;justify-content:space-between;gap:64px}.promo span{color:var(--sun)}.phone{width:265px;max-width:100%;border:7px solid var(--night);border-radius:30px;margin:auto;display:block}
footer{border-top:1px solid var(--line);margin-top:72px}.downloads a{color:var(--primary);font-weight:650;text-underline-offset:4px}
@media(max-width:900px){.wrap{padding:0 22px}.duo,.tri,.swatches{grid-template-columns:1fr}.swatches>div{display:grid;grid-template-columns:60px 1fr auto;gap:14px;align-items:center}.chip{height:46px;margin:0}.hero{padding:42px 22px;background-position:60% center}.hero p{font-size:17px;background:var(--night);padding:12px;border-radius:12px}.sample{align-items:start;flex-direction:column}.box{padding:22px}section{padding-top:60px}.tri p{min-height:0}header,footer,aside{font-size:12px}.logo{width:94px}}
</style>
<aside><div class="wrap flex"><b>Folio &nbsp; / &nbsp; Brand System · Fraunces</b><span>First edition · 2026</span></div></aside>
<main class="wrap"><header class="flex">${logo}<b>Field Atlas &nbsp; / &nbsp; Guidelines 01</b></header>
<div class="hero"><div class="caps">Brand identity system</div><h1>Folio</h1><p>A sunrise between two pages makes an offline library feel like the start of a journey.</p>
<div class="bar">${['accent','sun','paper','mint','primary'].map(k=>'<i style="flex:1;background:var(--'+k+')"></i>').join('')}</div></div>
${section(1,'Logo')}<h2>First light.</h2>Two folded leaves carry the sun. Keep the horizon level, the spine open and the sun in full view.
<div class="duo"><div class="tile">${logo}</div><div class="tile dark">${reverse}</div></div>
<div class="row">${[24,40,64,88].map(w=>'<img alt="Mark at '+w+' pixels" width="'+w+'" src="'+svg('mark')+'">').join('')} &nbsp; 24 / 40 / 64 / 88 px</div>
<p>Use the custom symbol alone from 24 px. Give it a quarter of its width on every side. The starter wordmark uses tightly spaced Fraunces. Use the outlined signature from 96 px, with the reverse version on pine.</p>
<div class="row downloads">${['mark','mono','signature','reverse','atlas','feature'].map(n=>'<a href="'+svg(n)+'" download="folio-'+n+'.svg">↓ '+n+'.svg</a>').join('')}</div></section>
${section(2,'Color')}<h2>Paper, pine and a little sun.</h2>
<div class="swatches">${Object.entries(colors).map(([k,v])=>'<div><div class="chip" style="background:var(--'+k+')"></div><b>'+k+'</b>'+v+'</div>').join('')}</div>
<div class="bar">${['paper','pine','mint','accent'].map((k,i)=>'<i style="flex:'+ [65,20,10,5][i]+';background:var(--'+k+')"></i>').join('')}</div>
<p>65% paper for reading, 20% pine for structure, 10% mint for selection and 5% warm highlights for discovery.</p>
<div class="duo"><div class="ratio">${[['ink','paper'],['neutral','paper'],['paper','primary'],['ink','sun'],['dew','night']].map(p=>contrast(...p)).join('')}</div>
<div><h3>Keep text clear</h3><ul><li>Avoid orange text on paper.</li><li>Pair green status marks with an explicit label.</li><li>Keep paragraphs off illustrations.</li><li>Save warm highlights for one action per panel.</li></ul>Ratios use sRGB relative luminance for solid colors.</div></div></section>
${section(3,'Typography')}<h2>Type with a point of view.</h2>
<p>Fraunces by Undercase Type, Phaedra Charles and Flavia Zimbardi. DM Sans by Colophon Foundry. Both are embedded from Google Fonts under the SIL Open Font License.</p>
${[['Display','60 / 650','Wild Earth'],['H2','38 / 650','Forests in the clouds'],['H3','24 / 650','Your collections'],['Body','17 / 400','Wind carries fog between branches.']].map(([role,size,t],i)=>'<div class="flex sample"><b>'+role+' · '+size+' px / weight</b><span class="'+(i<3?'display':'')+'" style="font-size:'+['clamp(36px,5vw,60px)','38px','24px','17px'][i]+'">'+t+'</span></div>').join('')}
<div class="duo"><div class="box"><h3>Aa Bb Cc Dd Éé Ññ Øø</h3><p>0123456789 · 1.8 GB · 42% &amp; →</p>Use a system fallback for scripts outside the family.</div>
<div class="box">400 &nbsp; Descriptions and hints<p style="font-weight:550">550 &nbsp; Filters and tags</p><b>650 &nbsp; Titles and primary actions</b></div></div></section>
${section(4,'Components')}<h2>Made for the journey.</h2>
<div class="row"><span class="example">Download</span><span class="example light">Open in place</span><span class="example warm">Resume →</span><strong>See all</strong><span class="example disabled">Queued</span></div>
<div class="duo"><div class="box"><label>Search your library<input type="search" value="cloud forest" readonly></label><label>Private note<input readonly value="Look up horizontal precipitation"></label><div class="row"><b class="tag light">✓ Offline</b><b class="tag warm">Paused · 42%</b></div></div>
<div class="box dark card"><div class="caps">Folio guide</div><h2>Wild Earth</h2>3 articles &nbsp; / &nbsp; 1 saved<span class="example warm">Read now →</span></div></div></section>
${section(5,'Spacing & grid')}<h2>Space to read.</h2>
<div class="row">${space.map((n,i)=>'<div class="scale"><div style="width:'+n+'px"></div>'+['2XS','XS','S','M','L','XL','2XL','3XL'][i]+' · '+n+'</div>').join('')}</div>
<div class="ruler">${'<i></i>'.repeat(12)}</div><p>12 columns · 2% gutters · 1180 px maximum · 40 px margins. At 900 px use a single column and 22 px margins. Android uses 20 dp edges and 48 dp touch targets.</p></section>
${section(6,'Voice & tone')}<h2>A companion in the field.</h2><div class="tri">
${[['Curious','Invite a specific discovery.','Why do mountains fold?','Unlock unlimited knowledge!'],['Plainspoken','Name the action and its cost.','Download 1.8 GB over Wi-Fi','Initiate transfer'],['Reassuring','Say what stays safe.','Your original file stays in place.','Proceed at your own risk.']].map(([a,b,c,d])=>'<div class="box"><h3>'+a+'</h3><p>'+b+'</p><strong>Use</strong><p>“'+c+'”</p><em>Avoid<br>“'+d+'”</em></div>').join('')}</div></section>
${section(7,'In use')}<div class="duo"><div class="box dark promo">${reverse}<h2>Take the world <span>offline.</span></h2><div class="example warm">Explore the library →</div></div><img class="phone" src="${data('library.png','image/png')}" alt="Folio on Android, showing the library and collection controls"></div></section>
<footer>${logo}<div>Field Atlas · 2026 · Folio · Fraunces &amp; DM Sans</div></footer></main></html>`
fs.writeFileSync('brand/Folio.html',html)
