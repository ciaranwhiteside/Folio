// Field Atlas panorama. Use a fixed seed so the treelines stay put on resize.
function drawLandscape(compact) {
  let seed = 136
  const random = () => (seed = seed * 16807 % 2147483647) / 2147483647
  let art = ''
  function path(d, fill, opacity=1) {
    art += `<path d="${d}" fill="${fill}" opacity="${opacity}"/>`
  }
  const width = compact ? 780 : 1600
  const shift = compact ? 350 : 0
  const sun = compact ? 682 : 1343
  const horizon = 686 + shift
  const height = compact ? 1330 : 1200
  art += `<defs>
    <linearGradient id="sky" x2="0" y2="1">
      <stop stop-color="#deefeb"/><stop offset=".35" stop-color="#f5f4dc"/>
      <stop offset=".63" stop-color="#ffe2a8"/><stop offset="1" stop-color="#ff9865"/>
    </linearGradient>
    <linearGradient id="water" x2="0" y2="1"><stop stop-color="#96c9b4"/><stop offset=".72" stop-color="#236658"/><stop offset="1" stop-color="#103c33"/></linearGradient>
    <path id="pine" d="M0 0 -8 28 -5 26 -14 48 -9 45 -19 69 -13 65 -23 90 -2 86 -2 100 2 100 2 86 23 90 13 65 18 68 10 45 14 48 5 26 8 28Z"/>
  </defs>`
  path(`M0 0H${width}V${horizon}H0Z`,'url(#sky)')
  for(let i=0;i<27;i++) {
    const x = Math.round(random()*width)-70
    const y = 125+Math.round(random()*405)+shift
    path(`M${x} ${y}q55 -7 90 -4q40 -14 104 4Z`, '#fffdf0', .48)
  }
  for (const r of [142,115,89]) {
    art += `<circle cx="${sun}" cy="${379+shift}" r="${r*(compact?.73:1)}" fill="${r===89?'#fffce1':'none'}" stroke="#fffde7" stroke-width="2" opacity="${r===89?1:.72}"/>`
  }
  for (const [x,y,s] of [[150,268,.8],[206,234,.55],[220,289,.42],[1400,210,.6],[1435,192,.4]]) {
    if (compact && x>226) continue
    art += `<path transform="translate(${compact?x*.78:x} ${y+shift+(compact?153:0)}) scale(${s})" d="M-28 -7 Q-10 -8 0 2 Q12 -10 30 -7 Q8 -4 0 9 Q-9 -3 -28 -7" fill="#31574e"/>`
  }
  art += `<g transform="translate(0 ${shift}) scale(${width/1600} 1)">`
  path('M0 456 176 376 237 406 317 364 409 429 477 415 633 509 830 480 929 494 1038 426 1110 457 1200 374 1236 399 1279 387 1360 436 1460 371 1531 406 1600 374V702H0Z','#edab74')
  path('M237 406 317 364 409 429 345 394 357 412 316 379 298 396 296 388Z M1110 457 1200 374 1236 399 1279 387 1241 413 1198 388 1208 414 1182 399Z','#fff0bc')
  path('M0 312 104 394 157 367 234 444 307 463 397 417 502 487 570 480 760 555 1050 503 1148 463 1195 474 1315 424 1395 475 1470 427 1544 365 1600 401V710H0Z','#96b2a0')
  path('M0 312 104 394 157 367 234 444 153 391 130 418 139 393 99 412 40 375 54 400 0 362Z','#f9e4b3')
  path('M1600 312 1530 358 1498 365 1395 475 1428 469 1531 405 1600 382Z','#f6ca8f')
  path('M0 395 69 412 142 458 259 481 355 543 454 534 688 616 890 625 1060 537 1179 506 1302 562 1383 511 1486 478 1600 384V710H0Z','#5b9486')
  path('M0 420 134 517 312 565 456 634 683 668 836 676 1106 615 1215 559 1363 575 1499 472 1600 445V700H0Z','#35786b')
  art+='</g>'
  path(`M0 ${horizon}H${width}V${height}H0Z`, 'url(#water)')
  for(let i=0;i<220;i++){
    const x = Math.round(random()*width)
    path(`M${x} ${horizon+Math.floor(random()*340)}h${12+Math.round(random()*110)}l-24 2Z`, '#ffebae', Math.abs(x-sun)<62?.72:.26)
  }
  for(const side of [0,1]) {
    art+=`<g transform="translate(${side*width} ${shift}) scale(${side?-1:1} 1)">`
    for (const [length,start,end,base,color,size] of [
      [.35,474,676,698,'#256355',45],[.215,560,728,751,'#174e45',89],
      [.125,690,861,901,'#0d3c36',158],[.22,929,1044,1200,'#092f2d',230]
    ]) {
      const n=Math.round(width*length)
      const y=x=>Math.round(start+(end-start)*x/n+Math.sin(x/45+side)*11)
      let shore='M0 '+y(0)
      for(let x=0;x<n;x+=6)shore+='L'+x+' '+y(x)
      path(shore+'L'+(n+32)+' '+base+' 0 '+(base+93)+'Z',color)
      for(let x=0;x<n;x+=Math.round(size*.065+random()*6)) {
        const h=Math.round((.15+random()**2)*size*(1-x/n*.76))
        art+=`<use href="#pine" transform="translate(${x} ${Math.round(y(x)-h*.84)}) scale(${h/100})" fill="${color}"/>`
      }
    }
    art+='</g>'
  }
  document.querySelector('.scene').innerHTML=`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width} ${height}" preserveAspectRatio="none">${art}</svg>`
}
const narrow=matchMedia('(max-width:720px)')
drawLandscape(narrow.matches)
narrow.addEventListener('change',()=>drawLandscape(narrow.matches))

const menu=document.querySelector('.menu')
document.addEventListener('click',event=>{
  const open=menu.contains(event.target)&&menu.getAttribute('aria-expanded')==='false'
  menu.setAttribute('aria-expanded',String(open))
})
document.addEventListener('keydown',event=>{
  if(event.key==='Escape' && menu.getAttribute('aria-expanded')==='true'){
    menu.setAttribute('aria-expanded','false')
    menu.focus()
  }
})
const viewer=document.querySelector('#viewer')
const picker=document.querySelector('#picker')
function zoom(image) {
  const full=viewer.querySelector('img')
  full.alt=image.alt
  full.src=image.src
  viewer.showModal()
}
document.querySelectorAll('[data-zoom]').forEach(link=>link.onclick=e=>{
  if(e.ctrlKey||e.metaKey||e.shiftKey)return
  e.preventDefault()
  zoom(link.querySelector('img'))
})
document.querySelectorAll('.guides img').forEach(image=>{
  const button=document.createElement('button')
  button.setAttribute('aria-label','Enlarge screenshot: '+image.alt)
  image.replaceWith(button)
  button.append(image)
  button.onclick=()=>zoom(image)
})
document.querySelectorAll('[data-platform]').forEach(link=>link.onclick=e=>{
  e.preventDefault()
  const build=document.querySelector(link.hash).cloneNode(true)
  const access=document.querySelector('#access').cloneNode(true)
  build.removeAttribute('id')
  access.removeAttribute('id')
  picker.querySelector('div').replaceChildren(build,access)
  picker.showModal()
})
for(const dialog of [picker,viewer]){
  dialog.querySelector('.close').onclick=()=>dialog.close()
  dialog.onclick=e=>{if(e.target===dialog)dialog.close()}
}
const preview=document.querySelector('.preview')
const screens={
  'windows-reader':preview.querySelector('img').cloneNode(),
  'windows-library':document.querySelector('.desktop img'),
  'android-reader':document.querySelector('.guides img[src$="android-reader.png"]')
}
const captions={
  'windows-reader':'Switch to dark paper for late nights. Press F11 on Windows to hide the controls.',
  'windows-library':'Keep several articles open in the sidebar. Use Ctrl + K to search across your library.',
  'android-reader':'Choose your type size, save a passage or add a note without leaving the article.'
}
const switches=document.querySelectorAll('[data-screen]')
switches.forEach(button=>button.onclick=()=>{
  const screen=button.dataset.screen
  const img=preview.querySelector('img')
  img.alt=screens[screen].alt
  img.src=preview.href=screens[screen].src
  preview.classList.toggle('mobile',screen.startsWith('android'))
  switches.forEach(item=>item.setAttribute('aria-pressed',String(item===button)))
  document.querySelector('#caption').textContent=captions[screen]
})
