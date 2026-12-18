// Original companion sculpts. Coordinates in model units, y down from crown.
import fs from 'node:fs';
import {crc32, deflateSync} from 'node:zlib';
import {createHash} from 'node:crypto';
const out='src/main/resources/assets/companions/';
fs.mkdirSync(out+'models',{recursive:true});
fs.mkdirSync('models',{recursive:true});
const u32=n=>{let b=Buffer.alloc(4);b.writeUInt32BE(n);return b};
function chunk(k,b){let d=Buffer.concat([Buffer.from(k),b]);return Buffer.concat([u32(b.length),d,u32(crc32(d))])}
const round=n=>Math.round(n*10000)/10000;
for(const dragon of [false,true]){
const name=dragon?'dragon':'fish';
const [dark,mid,hair,glow,shine,tip,dress,fold,light,rim,gem,eye,iris,ink]=
(dragon?'877094 b79fbd e3cddd f3e0eb fff7ff f9e9ff e4d3ec b095c1 fff5fa d6b280 e8abd2 665095 be94ed 593856':
'161338 282257 403c8c 6568bb a1acf9 79cafa 232041 14122b 504b84 f0c582 40dafa 22429d 42beff 221535').split(' ');
const pale='fff5ed',skin='ffdfcf',rose='ffa7aa',shade='e9aba1',white='ffffff';
const groups=[],elements=[],outliner=[],rig=[],palette=[];
let seq=0;
function id(){return createHash('sha1').update(name+seq++).digest('hex').slice(0,32).replace(/(.{8})(....)(....)(....)(.*)/,'$1-$2-$3-$4-$5')}
const bb=([x,y,z])=>[-x,32-y,z].map(round);
function group(parent,n,x,y,z,rx=0,ry=0,rz=0){
 const uuid=id(),node={uuid,children:[]};
 (parent?parent.node.children:outliner).push(node);
 groups.push({name:n,uuid,origin:bb([x,y,z]),rotation:[-rx,-ry,rz],children:[],visibility:!n.startsWith("closed"),export:true});
 let r={name:n,parent:parent?.r.name??'',pose:[x,y,z,rx,ry,rz],boxes:[]};
 rig.push(r);return {node,r};
}
function box(g,c,x,y,z,w,h,d,rz=0,rx=0,ry=0){
 if(!palette.includes(c))palette.push(c);
 let i=palette.indexOf(c),u=i%8*64,v=(i>>3)*64;
 let uuid=id(),faces={};
 for(const f of ['north','south','west','east','up','down'])faces[f]={uv:[u+1,v+1,u+63,v+63],texture:0};
 elements.push({uuid,name:g.r.name+'_'+g.r.boxes.length,type:'cube',from:bb([x+w/2,y+h/2,z-d/2]),to:bb([x-w/2,y-h/2,z+d/2]),origin:bb([x,y,z]),rotation:[-rx,-ry,rz].map(round),faces,box_uv:false,autouv:0,visibility:true,export:true});
 g.node.children.push(uuid);g.r.boxes.push([x,y,z,w,h,d,rx,ry,rz,i].map(round));
}
function line(g,c,a,b,w,d=w){
 let [x,y,z]=b.map((q,i)=>q-a[i]),l=Math.hypot(x,y,z);
 box(g,c,...a.map((q,i)=>(q+b[i])/2),w,l+.035,d,-Math.atan2(x,y)*180/Math.PI,Math.asin(z/l)*180/Math.PI);
}
function strand(g,points,widths,colors,depth=1){
 for(let i=0;i<points.length-1;i++)line(g,colors[i%colors.length],points[i],points[i+1],widths[i],widths[i]*depth);
}
const head=group(null,'head',0,10,0),body=group(null,'body',0,10,0);
box(head,skin,0,5.7,0,9.65,7.5,7.9);
box(head,skin,0,9.43,-.16,8.4,.74,7.45);
box(head,skin,0,9.91,-.13,6.85,.42,6.68);
box(head,mid,0,3.22,.68,10.87,4.33,9.28);
box(head,hair,0,1.89,.12,9.93,3.21,8.98);
box(head,hair,0,.37,.2,8.4,1.8,7.8);
box(head,glow,0,-.28,.35,6.7,.89,5.6);
for(const s of [-1,1]){
 const e=group(head,'eye'+s,s*2.43,7,-4);
 const closed=group(head,'closed'+s,s*2.43,7,-4);
 const x=s*2.43;
 box(e,white,x,7.09,-4.02,2.85,1.99,.16);
 box(e,ink,x,6.92,-4.14,1.97,2.22,.15);
 box(e,eye,x,7.14,-4.24,1.68,1.75,.12);
 box(e,iris,x,7.49,-4.33,1.56,.91,.1);
 box(e,ink,x,6.95,-4.39,.68,1.22,.09);
 box(e,white,x-.46,6.62,-4.46,.54,.55,.09);
 box(e,white,x+.45,7.47,-4.46,.29,.29,.09);
 box(e,ink,x,5.95,-4.2,3.01,.39,.24,-s*(dragon?5:2));
 box(e,ink,x+s*1.4,6.13,-4.18,.5,.86,.2,s*12);
 box(e,ink,x+s*1.73,5.81,-4.2,.86,.27,.25,-s*24);
 box(e,ink,x+s*1.72,6.1,-4.2,.62,.19,.24,-s*12);
 box(e,shade,x,8.15,-4.03,1.74,.15,.14);
 for(let j=-1;j<=1;j++)box(head,rose,s*3.31+j*.44,8.47,-3.99,.22,.46,.15,25);
 box(head,dark,x,5.22,-4.07,2.27,.17,.15,s*3);
 line(closed,ink,[x-1.47,7.24,-4.14],[x,6.8,-4.14],.33);
 line(closed,ink,[x,6.8,-4.14],[x+1.47,7.24,-4.14],.33);
 box(closed,ink,x+s*1.56,7.04,-4.15,.75,.22,.25,-s*29);
}
box(head,'a04e65',0,8.96,-4.01,1.14,.23,.19);
box(head,'a04e65',.68,8.83,-4.01,.39,.19,.2,-29);
if(!dragon){box(head,'b64c68',0,9.18,-4.03,1,.51,.18);box(head,rose,0,9.39,-4.15,.72,.25,.11)}
const fringe=group(head,'bangs',0,.3,-3.2);
for(let i=-3;i<=3;i++){
 let x=i*1.42, end=(dragon?[6.5,5.35,4.6,6.52,4.87,5.45,6.9]:[6.22,5.1,4.42,6.24,4.64,5.1,6.35])[i+3];
 let dx=dragon?-.78:1.03,z=-4.92+.064*x*x;
 let a=x*.74-dx,b=x*.93-dx*.44;
 strand(fringe,[[a,.1,z+1.9],[b,1.69,z+.12],[x,3.55,z-.12],[x+dx*.38,end-.68,z-.11],[x+dx*.55,end,z+.04]],[1.88,1.82,1.38,.61],[hair,hair,hair,mid],.56);
 box(fringe,glow,x-.2,2.65+.08*x*x,z-.6,1.12,.78,.21,-dx*15);
 box(fringe,shine,x+.15,2.49+.08*x*x,z-.74,.38,.4,.12,-dx*15);
}
for(const s of [-1,1]){
 box(head,hair,s*4.44,1.94,.39,2.34,3.91,7.62,-s*25);
 box(head,mid,s*5.05,6.27,.65,1.16,4.96,6.89);
 const lock=group(head,'lock'+s,s*4.9,3,-3.5);
 strand(lock,[[s*4.6,1,-2.8],[s*5.27,4,-3.45],[s*5.02,8,-3.83],[s*4.43,10.73,-3.63],[s*3.8,12.4,-3.47],[s*3.55,14.1,-3.61],[s*4.32,15.11,-3.72]],[1.72,1.37,1.14,.89,.57,.29],[hair,hair,mid,hair,glow,tip]);
 box(lock,glow,s*5.29,4.1,-4.25,.94,.78,.23);
 const back=group(head,'back'+s,s*3,4,3);
 for(let i=0;i<5;i++){
 let x=s*(.63+i*1.19),z=4.76-i*i*.22,h=(dragon?24:15)-i*.72+Math.sin(i*3.6);
 strand(back,[[x*.77,1.4,z-1],[x*.94,5.7,z],[x,h*.56,z+1.05],[x+s*.89,h*.79,z+1.65],[x+s*.57,h,z+2.28],[x+s*1.54,h+1.14,z+2.44]],[2.44,2.13,1.96,1.36,.61],[hair,mid,hair,glow,tip],1.19);
 }
 if(dragon){
 const horn=group(head,'horn'+s,4*s,1,0);
 for(let i=0;i<9;i++){
 let t=i/8,r=2.71-2.34*t,x=s*(4.53+1.37*Math.sin(t*2.64));
 box(horn,i%2?'f6e9ee':'e2cdda',x,1.06-i*.91,-1.54+t*1.5,r,1.05,r,s*35*Math.cos(t*2.64),-23);
 box(horn,'fff8f2',x,1.24-i*.91,-1.54+t*1.5,r+.05,.17,r+.05,s*35*Math.cos(t*2.64),-23);
 }
 }else{
 const ear=group(head,'fin'+s,s*5,6,-.6);
 for(let i=0;i<8;i++){
 const y=6.27+.14*i-.035*i*i;
 box(ear,i<4?glow:hair,s*(5.48+i*.73),y,-.88+i*.18,.96,2.44-i*.23,1.26-i*.1,-s*i*4);
 box(ear,'dedbff',s*(5.5+i*.73),y+1.25-i*.116,-.86+i*.18,.87,1.03-i*.106,1.17-i*.1,-s*i*4);
 }
 }
 const drop=group(head,'drop'+s,s*5.93,7.55,-2);
 line(drop,rim,[s*5.93,7.55,-2],[s*5.93,10.07,-2],.14);
 box(drop,rim,s*5.93,10.27,-2,.98,.98,.4,45);
 box(drop,gem,s*5.93,10.27,-2.27,.7,.7,.24,45);
}
const pin=group(head,'pin',4.97,2,-3.9);
if(!dragon){
 box(head,mid,4.23,-.94,2.53,3.94,3.94,4.7,12);
 for(let i=0;i<8;i++)box(head,hair,4.23+Math.cos(i*.785)*2.16,-.94+Math.sin(i*.785)*2.16,2.55,1.61,2.14,3.66,i*45);
}
for(let i=0;i<6;i++){
 let a=Math.PI*i/3,x=5.03+Math.sin(a)*1.03,y=2.27+Math.cos(a)*1.03;
 box(pin,dragon?dark:rim,x,y,-4.62,.83,1.87,.51,-60*i);
 box(pin,white,x,y,-4.96,.49,1.56,.25,-60*i);
 if(dragon)box(pin,mid,x,y,-5.13,.21,.97,.11,-60*i);
}
if(dragon)for(let j=0;j<4;j++){let a=j*1.570796;box(pin,shine,5.03+Math.cos(a)*.81,2.27+Math.sin(a)*.81,-5.16,1.38,.29,.19,45+j*90);}
box(pin,rim,5.03,2.27,-5.21,1.12,1.12,.34,45);
box(pin,gem,5.03,2.27,-5.48,.77,.77,.25,45);
for(let i=0;i<6;i++)box(pin,i===5?gem:rim,6.23,3.13+.39*i,-3.49,.31,.34,.32,45);
const curl=group(head,'curl',0,0,0);
let cp=dragon?[[0,.5,-2],[-.24,-1.56,-2],[.68,-2.84,-2],[2.22,-3.12,-2],[3,-2.41,-2]]:[[0,.4,-2],[-1,-1.86,-2],[-3.13,-2.9,-2],[-5.37,-2.36,-2],[-6.84,-.49,-2],[-6.52,1.13,-2]];
strand(curl,cp,[.53,.47,.38,.29,.16],[hair,glow,hair,mid,hair]);
box(body,skin,0,10.6,0,3.15,2.5,3);
box(body,fold,0,15,0,6.09,8.5,4.42);
box(body,dragon?light:'242034',0,14.6,-.49,4.8,7.66,3.73);
box(body,dragon?fold:'191425',0,11.14,0,4.66,1.52,4.79);
for(const s of [-1,1]){
 box(body,dress,s*2.49,14.68,-.05,1.7,7.84,4.74,-s*6);
 box(body,light,s*2.15,13.84,-2.54,1.34,5.87,.54,s*23);
 line(body,rim,[s*2.77,11.08,-2.91],[s*.61,16.62,-2.91],.2);
 line(body,rim,[s*1.9,11.85,-3],[0,13.43,-3],.12);
 const arm=group(body,s<0?'right_arm':'left_arm',s*3.72,11.9,0,0,0,-s*10);
 box(arm,dress,s*4.11,13.63,0,2.83,5.5,3.93);
 box(arm,light,s*4.18,11.75,0,3.06,1.06,4.12,10*s);
 const cuff=group(arm,'cuff'+s,s*4.14,15.64,0,-9);
 box(cuff,dress,s*4.15,17.28,0,dragon?4.27:3.43,4.9,dragon?5.2:4.36);
 for(let j=0;j<2;j++)box(cuff,j?rim:light,s*4.15,19.3-j*.67,0,dragon?4.4:3.56,.32,dragon?5.32:4.46);
 for(let j=-1;j<=1;j++)box(cuff,rim,s*4.15+j*.91,17.47-.54*Math.cos(j*2),dragon?-2.68:-2.28,.49,.49,.15,45);
 const hand=group(cuff,'hand'+s,s*4.15,19.54,0);
 box(hand,skin,s*4.15,20,0,1.99,1.6,2);
 box(hand,skin,s*3.26,20,-.9,.63,1.07,.6,-s*24);
 const leg=group(body,'leg'+s,s*1.61,18,0);
 box(leg,fold,s*1.61,24.1,0,2.68,11.6,3.05);
 box(leg,dress,s*1.61,29,0,2.99,4.6,3.42);
 box(leg,rim,s*1.61,27.1,0,3.12,.39,3.57);
 box(leg,fold,s*1.61,31,-.52,3.21,1.96,4.67);
 box(leg,light,s*1.61,31.74,-.52,3.34,.52,4.8);
 group(body,s<0?'right_wing':'left_wing',0,11,0);
}
box(body,rim,0,13.75,-3.14,1.35,1.35,.36,45);
box(body,gem,0,13.75,-3.4,.98,.98,.36,45);
box(body,fold,0,17.91,0,7.45,1.74,5.39);
box(body,rim,0,17.91,-2.82,2.04,1.53,.29);
box(body,gem,0,17.91,-3.02,1.37,.91,.23);
for(let i=0;i<16;i++){
 const a=i*Math.PI/8,x=Math.sin(a),z=-Math.cos(a);
 const panel=group(body,'panel'+i,x*3.24,18,z*2.41,0,-i*22.5,0);
 const len=dragon?8.23+Math.cos(a*4)*.35:7.36+2.16*z;
 for(let j=0;j<3;j++){

 box(panel,j===0?(i%2?dress:light):j===1?rim:fold,x*3.24,18+len*[.5,.88,.965][j],z*2.41-len*[.17,.3,.331][j],j===0?2.64:2.72,len*[1.05,.05,.123][j],j===0?.57:.71,-0,-19);
 }
 if(i%2===0)box(panel,dragon?light:rim,x*3.24,18+len*.73,z*2.41-len*.25-.39,.63,.63,.19,45,-19);
}
const tail=group(body,'tail',0,18,2.16);
const seg=group(tail,'curve',0,19.4,7);
const end=group(seg,'end',0,17.7,12);
strand(tail,[[0,18,2.16],[0,19.4,7]],[3.08],[hair]);
strand(seg,[[0,19.4,7],[0,17.7,12]],[2.42],[mid]);
strand(end,[[0,17.7,12],[0,14.3,15],[0,10.3,16]],[2.07,1.66],[hair,glow]);
if(dragon){
 for(let i=0;i<12;i++){
 let y=19.23-Math.max(0,i-3)*.89,z=4.2+i*1.03;
 box(i<3?tail:i<8?seg:end,shine,0,y-1.3,z,.45,1.63,1.35,0,33);
 }
 strand(end,[[0,10.3,16],[0,7.72,15.54],[0,6.22,14.22]],[1.39,.64],[shine,hair]);
}else for(const s of [-1,1]){
 const fluke=group(end,'fluke'+s,0,10.4,16);
 strand(fluke,[[0,10.4,16],[s*2.62,8.25,16],[s*5.43,7.74,16],[s*7.23,5.95,16]],[2.14,3.06,1.52],[hair,hair,glow],.47);
}
let pixels=Buffer.alloc(512*2049);
for(let y=0;y<512;y++)for(let x=0;x<512;x++){
 let k=palette[(y>>6)*8+(x>>6)]??white;
 const shade=(y%64<8?6:y%64>55?-9:0)+(x%64<6?3:0);
 for(let j=0;j<3;j++)pixels[y*2049+x*4+1+j]=Math.min(255,parseInt(k.slice(j*2,j*2+2),16)+shade);
 pixels[y*2049+x*4+4]=255;
}
let png=Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',Buffer.concat([u32(512),u32(512),Buffer.from([8,6,0,0,0])])),chunk('IDAT',deflateSync(pixels)),chunk('IEND',Buffer.alloc(0))]);
fs.writeFileSync(out+'textures/entity/'+name+'.png',png);
fs.writeFileSync(out+'models/'+name+'.json',JSON.stringify(rig));
const model={meta:{format_version:'5.0',model_format:'free',box_uv:false},name,resolution:{width:512,height:512},elements,groups,outliner,textures:[{name:name+'.png',uuid:id(),id:'0',width:512,height:512,uv_width:512,uv_height:512,source:'data:image/png;base64,'+png.toString('base64'),internal:true,visible:true}]};
fs.writeFileSync('models/'+name+'.bbmodel',JSON.stringify(model));
console.log(name,groups.length,elements.length);
}
