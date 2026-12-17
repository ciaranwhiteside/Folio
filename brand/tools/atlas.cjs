// npm install --prefix build/identity @resvg/resvg-js
const fs=require('fs'), {Resvg}=require('../../build/identity/node_modules/@resvg/resvg-js')
let seed=4381, rand=()=> (seed=seed*16807%2147483647)/2147483647
const read=n=>fs.readFileSync('brand/'+n+'.svg','utf8')
function render(n,svg,width){
 if(svg)fs.writeFileSync('brand/'+n+'.svg',svg)
 return new Resvg(svg||read(n),{fitTo:{mode:'width',value:width}}).render().asPng()
}
let scene='<defs><linearGradient id="light" x2="0" y2="1"><stop stop-color="#407b76"/><stop offset=".53" stop-color="#ffe8aa"/><stop offset="1" stop-color="#ff975b"/></linearGradient><linearGradient id="lake" x2="0" y2="1"><stop stop-color="#9fdec4"/><stop offset="1" stop-color="#135349"/></linearGradient><linearGradient id="shade"><stop stop-color="#082c28"/><stop offset=".6" stop-color="#092e28" stop-opacity="0"/></linearGradient></defs><rect width="1200" height="650" fill="url(#light)"/>'
function path(c,d,opacity=1){scene+='<path opacity="'+opacity+'" fill="'+c+'" d="'+d+'"/>'}
for(let r of [151,121,91])scene+='<circle cx="888" cy="254" r="'+r+'" fill="'+(r===91?'#fff5be':'none')+'" stroke="#fff5be" stroke-opacity=".68" stroke-width="2"/>'
for(let j=0;j<23;j++){
 let x=Math.round(rand()*1200),y=Math.round(rand()*175)
 path('#ffe5af','M'+x+' '+y+'q100 -16 184 0Z',.29)
}
path('#ce8557','M0 270L490 172L638 293L763 221L845 308L930 273L982 294L1150 212L1200 282V460H0Z')
path('#fdd497','M763 221L845 308L786 265L799 287L756 253L723 274Z')
path('#699383','M0 128L526 204L746 318L800 311L891 358L960 317L1101 199L1200 248V450H0Z')
path('#3b756b','M1200 195L1123 236L1019 325L968 334L852 396H1200Z')
path('#265d53','M0 125L501 241L679 324L741 332L921 401H0Z')
path('url(#lake)','M0 394H1200V650H0Z')
for(let j=0;j<135;j++){
 let x=Math.round(rand()*1200),y=395+Math.round(rand()*245)
 path('#ffe4a2','M'+x+' '+y+'h'+Math.round(rand()*127)+'l-42 2Z',.35)
}
for(let j=0;j<26;j++)path('#ffe5a4','M'+(838+Math.floor(rand()*67))+' '+(395+j*8)+'h'+Math.floor(rand()*57+16)+'l-32 4Z',.88-j*.024)
function fir(x,y,h,c){
 scene+='<g transform="translate('+x+' '+y+') scale('+(h/100).toFixed(2)+')">'
 path(c,'M0 -100L9 -72L5 -74L15 -54L10 -55L19 -34L12 -36L23 -13L2 -16V0H-2V-16L-21 -12L-13 -32L-18 -31L-9 -55L-14 -52L-5 -76L-9 -72Z')
 scene+='</g>'
}
for(let [start,end,base,slope,c] of [[0,778,438,-.10,'#154f47'],[1200,970,463,.22,'#124039'],[0,660,586,-.25,'#0c352e'],[1200,926,660,.37,'#0a332d']]){
 let height=x=>Math.round(base+(x-start)*slope)
 path(c,'M'+start+' '+base+'L'+end+' '+height(end)+'l-3 5L'+start+' '+(base+49)+'Z')
 for(let x=start; Math.abs(x-end)>4;x+=start? -5:5)fir(x,height(x)+4,Math.ceil(12+Math.abs(x-end)*rand()*.58),c)
}
for(let [x,y,s] of [[715,137,1],[757,105,.7],[685,111,.52]])scene+='<path transform="translate('+x+' '+y+') scale('+s+')" fill="#103c33" d="M-25 -10Q-9 -11 0 -2Q6 -16 26 -16Q8 -11 1 4Q-8 -6 -25 -10"/>'
scene+='<rect width="1200" height="650" fill="url(#shade)"/>'
let atlas='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 650">'+scene+'</svg>'
fs.writeFileSync('app/src/main/res/drawable-nodpi/atlas.png',render('atlas',atlas,1080))
fs.writeFileSync('brand/icon.png',render('mark',null,512))
let promo='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 500"><g transform="translate(0 -26) scale(.854)">'+scene+'</g><g transform="translate(83 164) scale(1.54)">'+read('reverse').replace(/^<svg[^>]*>|<\/svg>/g,'')+'</g></svg>'
fs.writeFileSync('brand/feature.png',render('feature',promo,1024))
