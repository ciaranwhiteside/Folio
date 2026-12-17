// From the project root: npm install --prefix build/identity @resvg/resvg-js@2.6.2
// node brand/tools/topics.cjs (ImageMagick provides the WebP encoder)
const fs = require('node:fs')
const {Resvg} = require('../../build/identity/node_modules/@resvg/resvg-js')
const repeat=(n,f)=>Array.from({length:n},(_,i)=>f(i)).join('')
const path=(c,d)=>'<path fill="#'+c+'" d="'+d+'"/>'
const disc=(x,y,r,c)=>'<circle cx="'+x+'" cy="'+y+'" r="'+r+'" fill="#'+c+'"/>'
const line=(d,c,w=2)=>'<path fill="none" stroke="#'+c+'" stroke-width="'+w+'" stroke-linecap="round" d="'+d+'"/>'
const star=(x,y,r)=>'<path fill="#fff2b9" transform="translate('+x+' '+y+') scale('+r/10+')" d="M0 -10Q1 0 9 0Q1 0 0 10Q-1 0 -9 0Q-1 0 0 -10Z"/>'
const globe=
'<g transform="rotate(19 100 87)">'+
line('M100 9V165 M100 16 A71 71 0 0 0 100 158','f6b663',6)+disc(100,87,60,'57b5b4')+
path('277783','M75 32A60 60 0 1 0 153 115Q111 151 75 118T75 32Z')+
path('ffdb8d','M57 47L76 34 95 33 100 40 88 45 85 53 75 57 71 69 76 76 88 74 84 84 91 92 80 91 69 83 58 82 47 66Z M86 90L99 90 116 99 125 112 116 115 114 127 105 135 100 144 93 133 95 115 86 109 83 99Z M116 33L131 38 128 49 118 54 110 48Z M137 55L147 51 157 69 149 77 140 72 135 83 144 89 158 87 155 106 146 116 132 106 128 89 119 85 125 71 136 66Z')+
'<g opacity=".58">'+line('M40 87H160 M49 56Q100 72 151 56 M49 118Q100 102 151 118 M99 27C62 37 62 137 99 147 M101 27C138 37 138 137 101 147','fff2bd',1.4)+'</g></g>'+
path('ffc36c','M94 151H106V168L133 177V183H67V177L94 168Z')+line('M73 178H127','fff1bd',3)+star(161,30,13)+star(43,151,9)
const travel=
disc(136,62,42,'ffdf93')+path('f9b877','M-70 143L21 68 43 80 89 23 154 97 174 69 251 152 251 220H-70Z')+
path('fff3cf','M47 75L89 23 135 75 104 60 101 70 87 53 72 66 73 56Z')+
path('568c81','M-30 139L23 74 32 100 56 82 98 133 172 82 230 115V205H-30Z')+
path('185952','M-25 177L82 96 151 155 202 106 230 200H-25Z')+
'<g transform="rotate(-8 100 140)">'+path('122f32','M-25 143H228V150H-25Z')+
repeat(6,i=>'<g transform="translate('+(i*44-32)+' 149)">'+path('f98450','M0 0H44V80H37V26C37 1 7 1 7 26V80H0Z')+'</g>')+
path('fff1cb','M-10 119H141Q155 119 170 141H-10Z')+path('e45535','M-10 133H162L170 141H-10Z')+
repeat(8,i=>line('M'+(i*19)+' 127h10','164145',6))+'</g>'+
repeat(6,i=>'<g transform="translate('+(138+i*14)+' '+(182-i%3*20)+')">'+path('0d3735','M-18 26L-6 0H-13L0 -34 13 0H6L18 26Z')+'</g>')+
line('M129 36q6 -2 10 4q2 -6 10 -6 M154 46q4 -2 7 3q3 -5 7 -5','854432',2)
const books=
disc(109,98,73,'ffb462')+star(37,42,12)+star(137,17,8)+
'<g transform="rotate(-6 100 145)">'+path('183e3b','M171 130H45C20 130 20 170 45 170H171Z')+
path('ffdfa2','M170 137H114Q109 151 114 163H170Q164 150 170 137Z')+
line('M45 137v26M56 137v26M96 137v26','efab58',3)+star(76,150,10)+'</g>'+
'<g transform="rotate(4 100 115)">'+path('9b3036','M34 94H160C184 94 184 132 160 132H34Z')+
path('ffedc1','M34 101H131Q136 115 131 125H34Q42 114 34 101Z')+line('M51 111H114M54 117H85','d89d66')+path('167468','M91 110H106V147L98 139 91 147Z')+'</g>'+
path('2f3a49','M18 54L99 78 182 54 171 87 102 104 31 88Z')+
path('fff4ce','M23 47Q75 43 100 69Q119 41 173 41L166 80Q129 78 100 98Q71 77 34 81Z')+
path('ffe0a0','M100 69Q119 41 173 41L166 80Q129 78 100 98Z')+
line('M37 58Q70 56 91 76M44 68Q72 66 90 84M110 75Q131 55 158 54M111 84Q132 66 155 65','c38d60',2.8)
const talks=
disc(100,88,71,'ed734f')+
repeat(2,i=>repeat(5,j=>line('M'+(i?152+j*9:48-j*9)+' '+(82-[17,31,12,23,6][j])+'v'+[34,62,24,46,12][j],'ffd77e',5)))+
line('M62 87V101A38 38 0 0 0 138 101V87M100 140V173M75 175H125','ffeab1',9)+
'<rect x="72" y="30" width="56" height="95" rx="28" fill="#2c2544"/><rect x="76" y="30" width="48" height="88" rx="24" fill="#ffe8ae"/>'+
repeat(5,i=>line('M75 '+(51+i*11)+'h15M110 '+(51+i*11)+'h15','443052',5))+
star(43,30,10)+star(158,143,13)
const words=
disc(98,97,78,'90bcd1')+
path('193667','M68 132V69Q68 57 82 57H169Q182 57 182 71V145Q182 158 168 158H160L157 179 133 158H81Q68 158 68 145Z')+
path('fff0bd','M19 46Q19 33 34 33H104Q117 33 117 46V111Q117 122 105 122H64L35 145 38 122H31Q19 122 19 109Z')+
path('b74937','M40 105V100L48 98 66 50H75L95 98 102 100V105H75V100L81 98 77 87H59L55 98 63 100V105Z M61 81H75L68 61Z').replace('<path','<path fill-rule="evenodd"')+
line('M139 88l4 8M124 103H164M154 103Q147 132 117 142M129 112Q139 133 165 141','ffd992',6)+star(147,29,14)+star(63,162,10)
const library=repeat(4,i=>'<g transform="translate('+(30+i*35)+' '+[46,25,42,35][i]+')">'+
'<rect width="32" height="'+[119,140,123,130][i]+'" rx="5" fill="#'+['e89157','85c7a8','f3cb78','fff2c7'][i]+'"/>'+line('M5 13h22M5 18h22M5 33h22M5 38h22M5 103h22','154941',2)+'</g>')+star(73,100,9)
const scenes={library:['103c33','287764',library],wikipedia:['10453f','268777',globe],wikivoyage:['124f58','6cb4c0',travel],gutenberg:['833440','da6b42',books],ted:['322340','89456d',talks],wiktionary:['21396b','477eb8',words]}
fs.mkdirSync('brand/topics',{recursive:true})
for(const [key,[dark,light,art]] of Object.entries(scenes)){
 for(const wide of [false,true]){
  const width=wide?440:200,x=wide?242:0
  const field=repeat(9,i=>'<circle cx="'+(x+100)+'" cy="100" r="'+(89+i*17)+'" fill="none" stroke="#fff1c4" stroke-opacity=".16" stroke-width="1"/>')
  let svg='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 '+width+' 200" width="'+width+'" height="200"><defs><linearGradient id="g" x2="1" y2=".6"><stop stop-color="#'+dark+'"/><stop offset="1" stop-color="#'+light+'"/></linearGradient></defs><rect width="100%" height="100%" fill="url(#g)"/>'+field+'<g transform="translate('+x+' 0)">'+art+'</g>'+(wide?'<defs><linearGradient id="fade"><stop stop-color="#'+dark+'"/><stop offset=".67" stop-color="#'+dark+'" stop-opacity="0"/></linearGradient></defs><rect width="100%" height="100%" fill="url(#fade)"/>':'')+'</svg>'
  if(wide){
   svg=svg.replace(' 200" width="440" height="200"', ' 360" width="440" height="360"')
       .replace(field, '<g transform="translate(0 80)">'+field+'</g>')
       .replace('translate(242 0)','translate(242 80)')
       .replace('offset=".67"','offset=".71"')
   if(key==='wikivoyage')svg=svg.replace(art,'<defs><clipPath id="port"><circle cx="100" cy="100" r="89"/></clipPath></defs><g clip-path="url(#port)">'+art+'</g>')
  }
  const file='topic_'+key+(wide?'_wide':'')
  fs.writeFileSync('brand/topics/'+file+'.svg',svg)
  if(!wide && key!=='library'){
   const artCard=svg.replace('0 0 200 200" width="200"','0 0 340 200" width="340"')
      .replace(field,'<g transform="translate(70 0)">'+field+'</g>')
      .replace('translate(0 0)','translate(70 0)')
   const card=key==='wikivoyage'?artCard.replace(art,'<defs><clipPath id="port"><circle cx="100" cy="100" r="97"/></clipPath></defs><g clip-path="url(#port)">'+art+'</g>'):artCard
   const pixels=new Resvg(card,{fitTo:{mode:'width',value:680}}).render().asPng()
   require('node:child_process').execFileSync('magick',['png:-','-quality','92','app/src/main/res/drawable-nodpi/'+file+'_card.webp'],{input:pixels})
  }
  const input=new Resvg(svg,{fitTo:{mode:'width',value:wide?1100:420}}).render().asPng()
  require('node:child_process').execFileSync('magick',['png:-','-quality','92','app/src/main/res/drawable-nodpi/'+file+'.webp'],{input})
 }
}
