import {readFileSync, mkdirSync, writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';

const root=fileURLToPath(new URL('../../src/main/resources/',import.meta.url));
const families=JSON.parse(readFileSync(join(root,'templates/premium-families.json'),'utf8'));
const palettes={
  'floral-romance':['#FFF8ED','#F5E6DF','#365447','#B97383','#E8B7BA','#77917C'],
  'divine-heritage':['#234D3D','#142F29','#FFF3D9','#B38A42','#D8B674','#527D60'],
  'black-gold':['#19191D','#101015','#F4E9D4','#C6A15B','#F2D89C','#52452F'],
  'modern-elegance':['#FAF7EF','#E9EBE0','#263C32','#657E6D','#A1B19C','#CBD6C6'],
  'royal-palace':['#19273E','#0A1426','#FFF0D7','#BC8D59','#F1CA94','#805061'],
};

const line=(d,stroke,width=2,opacity=1)=>`<path d="${d}" fill="none" stroke="${stroke}" stroke-width="${width}" opacity="${opacity}" stroke-linecap="round" stroke-linejoin="round"/>`;
const fill=(d,color)=>`<path d="${d}" fill="${color}"/>`;
const circle=(cx,cy,r,color)=>`<circle cx="${cx}" cy="${cy}" r="${r}" fill="${color}"/>`;
const rect=(x,y,w,h,color,stroke='none',sw=1,r=0)=>`<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="${color}" stroke="${stroke}" stroke-width="${sw}"/>`;
const group=(transform,body)=>`<g transform="${transform}">${body}</g>`;
const sequence=(n,draw)=>Array.from({length:n},(_,i)=>draw(i)).join('\n');
const oval=(x,y,rx,ry,color)=>`<ellipse cx="${x}" cy="${y}" rx="${rx}" ry="${ry}" fill="${color}"/>`;
const diamond=(x,y,r,color)=>fill(`M${x} ${y-r}l${r} ${r}l-${r} ${r}l-${r} -${r}Z`,color);

function stem(ink,leaves) {
  return line('M0 178C12 92 60 19 147 -42M13 133Q-3 69 -22 42M40 87Q85 75 137 86M65 54Q45 11 53 -23',ink,2.7)
    +sequence(8,i=>group(`translate(${14+i*16} ${126-i*21}) rotate(${i%2?61:-44})`,
      fill('M0 0C-31 -31 -20 -62 0 -81C17 -66 32 -32 0 0Z',leaves[i%leaves.length])+line('M0 -7L0 -65',ink,1,.6)));
}
function bloom(petal,edge) {
  return sequence(8,i=>group(`rotate(${i*45})`,
    `<path d="M0 -5C-40 -15 -40 -63 2 -72C31 -68 40 -25 0 -5Z" fill="${petal}" stroke="${edge}" stroke-width="2"/>`))
    +sequence(5,i=>group(`rotate(${18+i*72}) scale(.55)`,line('M0 -7C-40 -15 -40 -65 11 -63C35 -50 28 -24 0 -7',edge,2.4)))
    +circle(0,0,12,edge)+circle(-3,-3,4,'#FFF3CA');
}
function lamp(gold,light) {
  return fill('M-62 16Q-46 62 0 68Q46 62 62 16Q0 37 -62 16Z',gold)+line('M-52 21Q0 40 52 21M-26 72H26',light,3)
    +fill('M0 16C-31 3 -17 -29 5 -61C17 -22 31 0 0 16Z',light)+fill('M0 13Q-14 2 2 -23Q15 -1 0 13Z','#D98A45');
}
function pavilion(gold,wall,deep) {
  return fill('M-284 144H284V172H-284ZM-250 92H250V144H-250ZM-204 45H204V92H-204ZM-142 -10H142V45H-142ZM-81 -66H81V-10H-81ZM-28 -106H28V-66H-28Z',wall)
    +line('M-285 144H285M-252 92H252M-207 45H207M-148 -10H148M-88 -66H88M0 -106V-133',gold,4)
    +sequence(7,i=>group(`translate(${(i-3)*60} 90)`,fill('M-17 53V22Q0 -12 17 22V53Z',deep)))
    +sequence(5,i=>group(`translate(${(i-2)*61} 44)`,line('M-10 30V14Q0 -7 10 14V30',gold,2)));
}
function palace(gold,wall,deep) {
  return fill('M-345 103H345V157H-345ZM-290 30H290V104H-290ZM-168 -10C-166 -50 -72 -61 0 -147C72 -61 166 -50 168 -10V30H-168Z',wall)
    +line('M-347 103H347M-291 29H290M-171 -8H171M0 -146V-174',gold,3)
    +sequence(9,i=>group(`translate(${(i-4)*68} 42)`,fill('M-21 62V29Q-19 10 0 -3Q19 10 21 29V62Z',deep)+line('M-21 62V29Q-19 10 0 -3Q19 10 21 29V62',gold,2)));
}
function decoFan(gold,radius) {
  return sequence(17,i=>{
    const theta=Math.PI*i/16;
    return line(`M0 0L${Math.round(radius*Math.cos(theta))} ${Math.round(-radius*Math.sin(theta))}`,gold,i%4===0?3:1.2,.77);
  })+line(`M-${radius} 0A${radius} ${radius} 0 0 1 ${radius} 0`,gold,3);
}
function mark(key,ink,accent,light) {
  switch(key) {
    case 'engagement': return `<circle cx="-20" cy="7" r="32" fill="none" stroke="${accent}" stroke-width="5"/><circle cx="20" cy="7" r="32" fill="none" stroke="${accent}" stroke-width="5"/>`+diamond(0,-42,13,light);
    case 'mehendi': return line('M-48 25Q-48 -38 3 -43Q57 -44 56 4Q55 42 18 42Q-11 42 -12 15Q-12 -7 8 -8Q25 -8 25 9',accent,4)+circle(10,12,6,light);
    case 'haldi': return fill('M0 -57C-24 -23 -53 3 -43 32C-32 67 32 67 43 32C53 3 24 -23 0 -57Z',accent)+line('M-15 33Q-28 16 -12 -7',light,4);
    case 'tilak': return diamond(0,0,52,accent)+diamond(0,0,37,light)+circle(0,0,12,ink);
    case 'sangeet': return line('M-26 43V-35L40 -51V22M-26 -16L40 -32',accent,5)+oval(-41,45,19,12,light)+oval(25,25,19,12,light);
    case 'wedding': case 'primary': return line('M-56 49V-4Q-56 -27 0 -58Q56 -27 56 -4V49M-35 49V1Q-35 -15 0 -33Q35 -15 35 1V49',accent,4)+diamond(0,24,9,light);
    case 'reception': return sequence(6,i=>group(`rotate(${i*60})`,line('M0 -12V-52M-9 -34L0 -42L9 -34',accent,3)))+circle(0,0,10,light);
    case 'couple': return line('M-57 0C-57 -30 -25 -39 0 -1C25 39 57 30 57 0C57 -30 25 -39 0 -1C-25 39 -57 30 -57 0Z',accent,4);
    case 'closing': return line('M-62 22Q-21 -16 0 17Q21 -16 62 22',accent,4)+diamond(0,-12,12,light);
    default: return diamond(0,0,53,accent)+diamond(0,0,39,light)+diamond(0,0,19,accent);
  }
}
function artwork(art,height,key) {
  const [paper,shade,ink,metal,light,leaf]=palettes[art];
  const portrait=height===1920;
  const emblemY=portrait?(key==='opening'?365:405):197;
  const accent=key==='haldi'?'#C48738':key==='mehendi'?'#72977A':key==='reception'?'#CB9998':metal;
  const wash=`<defs><linearGradient id="paper" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${paper}"/><stop offset="1" stop-color="${shade}"/></linearGradient></defs>`;
  let surround;
  switch(art) {
    case 'floral-romance': {
      const spray=stem('#58755F',[leaf,'#ADB69A','#7C9582'])+
        group('translate(123 -39) scale(.73)',bloom(light,accent))+
        group('translate(25 43) scale(.5)',bloom('#D99BA7','#A96777'))+
        group('translate(188 -6) scale(.36)',bloom('#F2CCC9','#B87889'));
      surround=rect(60,64,960,height-128,'none','#D5A9A3',2,8)
        +rect(77,81,926,height-162,'none','#DCC2B7',1,6)
        +group(portrait?'translate(125 200) rotate(-17) scale(1.42)':'translate(91 134) rotate(-23) scale(1.12)',spray)
        +group(portrait?'translate(955 200) scale(-1 1) rotate(-17) scale(1.12)':'translate(989 130) scale(-1 1) rotate(-23) scale(.96)',spray)
        +group(portrait?`translate(948 ${height-188}) rotate(165) scale(1.55)`:'translate(1000 1295) rotate(163) scale(.94)',spray)
        +group(`translate(132 ${height-156}) scale(-1 1) rotate(157) scale(.72)`,spray);
      break;
    }
    case 'divine-heritage':
      surround=rect(58,58,964,height-116,'none',metal,3,5)+rect(73,74,934,height-148,'none',light,1,4)
        +line(`M150 ${height-145}V373Q150 257 266 230Q315 168 385 177Q475 113 540 86Q605 113 695 177Q765 168 814 230Q930 257 930 373V${height-145}`,metal,3)
        +group(`translate(540 ${height-(portrait?245:137)}) scale(${portrait?1.18:.63})`,pavilion(light,leaf,shade))
        +group(portrait?'translate(147 271) rotate(-31) scale(1.06)':'translate(148 159) rotate(-31) scale(.75)',stem(light,[leaf,'#456F55','#64835E']))
        +group(portrait?'translate(933 271) scale(-1 1) rotate(-31) scale(1.06)':'translate(932 159) scale(-1 1) rotate(-31) scale(.75)',stem(light,[leaf,'#456F55','#64835E']))
        +[227,853].map(x=>group(`translate(${x} ${height-153}) scale(.6)`,lamp(metal,light))).join('');
      break;
    case 'black-gold':
      surround=sequence(3,i=>{
        const a=62+i*16,b=1080-a,d=height-a,j=114+i*17;
        return line(`M${a} ${j}L${j} ${a}H${1080-j}L${b} ${j}V${height-j}L${1080-j} ${d}H${j}L${a} ${height-j}Z`,metal,i===0?3.4:1.5,.81);
      })+group(`translate(540 ${portrait?261:158})`,decoFan(metal,portrait?137:79))
        +group(`translate(540 ${height-(portrait?209:113)}) rotate(180)`,decoFan(metal,portrait?215:106))
        +[124,956].map(x=>diamond(x,height/2,22,metal)).join('');
      break;
    case 'modern-elegance':
      surround=rect(0,0,131,height,shade)+rect(73,73,929,height-146,'none',metal,1.5)
        +rect(99,98,4,height-196,light)
        +line('M153 151H454M835 151H934M153 165H315',metal,2)
        +line(`M155 ${height-168}H935M155 ${height-147}H287M715 ${height-147}H935`,metal,2)
        +group(portrait?'translate(867 214) rotate(39) scale(.83)':'translate(908 179) rotate(39) scale(.64)',stem(metal,[leaf,light,'#8FA58E']))
        +group(`translate(141 ${height-(portrait?270:161)}) rotate(215) scale(${portrait?.83:.54})`,stem(metal,[leaf,light,'#8FA58E']));
      break;
    default:
      surround=rect(62,56,956,height-112,'none',metal,3,16)+rect(76,69,928,height-138,'none',light,1,12)
        +line(`M149 ${height-120}V361Q149 286 262 246Q375 220 540 92Q705 220 818 246Q931 286 931 361V${height-120}`,metal,3)
        +group(`translate(540 ${height-109}) scale(.50)`,palace(light,leaf,shade));
  }
  const emblem=portrait||art==='royal-palace'?group(`translate(540 ${emblemY}) scale(${portrait?1:.55})`,mark(key,ink,accent,light)):'';
  return wash+rect(0,0,1080,height,'url(#paper)')+surround+emblem;
}
const wrap=(height,body)=>`<svg xmlns="http://www.w3.org/2000/svg" width="1080" height="${height}" viewBox="0 0 1080 ${height}">\n${body}\n</svg>\n`;

function staticLayout(art) {
  const ink=palettes[art][2];
  const vertical=art==='modern-elegance'?-19:art==='royal-palace'?22:0;
  const slots=[
    ['CARD_FAMILY',242,66,31,24,2],['CARD_TITLE',324,88,52,33,2],
    ['BRIDE_NAME',443,140,79,33,3],['CARD_AND',587,54,32,25,1],
    ['GROOM_NAME',651,141,79,33,3],['CARD_INVITE',810,74,27,21,2],
    ['WEDDING_DATE',903,75,41,25,2],['VENUE',993,137,34,22,4],
  ];
  const text=slots.map(([key,top,height,size,min,lines])=>
    `<text x="540" y="${top+height/2}" data-top="${top+vertical}" data-height="${height}" data-width="${key==='CARD_FAMILY'?520:742}" data-min="${min}" data-lines="${lines}" font-size="${size}" fill="${ink}">{{${key}}}</text>`).join('\n');
  return wrap(1350,artwork(art,1350,'wedding')+text);
}

const ceremonyTypes=['ENGAGEMENT','MEHENDI','HALDI','TILAK','SANGEET','WEDDING','RECEPTION','CUSTOM'];
function movie(family) {
  const ink=palettes[family.art][2];
  const slots=(data)=>data.map(([slot,y,width,height,fontSize,minFontSize,lines])=>
    ({slot,y,width,height,fontSize,minFontSize,lines,fill:ink}));
  const chapter=(key,kind,durationMs,text,motion='SLOW_ZOOM_IN')=>({
    key,kind,durationMs,layoutAssetId:key,textSlots:slots(text),
    transitionOut:{type:key==='closing'?'CUT':'CROSSFADE',durationMs:key==='closing'?0:500}, motion,
  });
  const eventFields=[
    ['KICKER',567,710,70,41,27,1],['TITLE',680,750,184,79,36,3],
    ['DATE',908,730,94,50,29,2],['TIME',1012,715,72,41,28,1],
    ['VENUE',1094,740,200,48,27,4],['CITY',1302,735,112,40,25,3],
  ];
  const scenes=[
    chapter('opening','OPENING',4000,[['MONOGRAM',568,705,222,112,55,1],
      ['KICKER',817,748,76,42,28,2],['TITLE',932,760,208,83,38,3]]),
    chapter('couple','COUPLE_REVEAL',6000,[['KICKER',526,744,94,42,26,2],
      ['BRIDE',661,760,239,100,37,3],['CONNECTOR',910,708,67,45,29,1],
      ['GROOM',984,760,239,100,37,3]]),
    chapter('ceremony','CEREMONY',5000,eventFields,'SLOW_PAN'),
    chapter('primary','PRIMARY_WEDDING',6000,eventFields),
    chapter('closing','CLOSING',4000,[['KICKER',570,745,105,45,28,2],
      ['CLOSING',727,748,320,74,32,5],['HASHTAG',1090,743,184,43,27,3]],'NONE'),
  ];
  const ceremonyLayouts=Object.fromEntries(ceremonyTypes.map(type=>[type,type.toLowerCase()]));
  const keys=[...scenes.map(scene=>scene.key),...Object.values(ceremonyLayouts)];
  const assets=Object.fromEntries(keys.map(key=>[key,{path:`scenes/${key}.svg`,mediaType:'image/svg+xml'}]));
  return {templateCode:family.cinematicCode,templateVersion:family.cinematicVersion,schemaVersion:1,
    displayNames:family.names,canvas:{width:576,height:1024},scenes,assets,ceremonyLayouts};
}

const requested=process.argv[2];
const selection=requested?families.filter(family=>family.art===requested):families;
if(!selection.length) throw new Error('Unknown artwork family');
for(const family of selection) {
  writeFileSync(join(root,'templates/wedding',family.art+'.svg'),staticLayout(family.art));
  if(family.art==='royal-palace') continue;
  const manifest=movie(family);
  const directory=join(root,'cinematic',manifest.templateCode,'v1');
  mkdirSync(join(directory,'scenes'),{recursive:true});
  for(const [key,asset] of Object.entries(manifest.assets))
    writeFileSync(join(directory,asset.path),wrap(1920,artwork(family.art,1920,key)));
  writeFileSync(join(directory,'template.json'),JSON.stringify(manifest,null,2)+'\n');
}
