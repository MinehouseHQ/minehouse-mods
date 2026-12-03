// Рисует картинки окна розлива из pour_art.html браузером без окна: node tools/pour_art.js
const {execFileSync}=require('child_process'),fs=require('fs'),path=require('path');
const edge=process.env.CHROME||'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const page='file:///'+path.resolve(__dirname,'pour_art.html').split(path.sep).join('/');
const dom=execFileSync(edge,['--headless','--disable-gpu','--virtual-time-budget=5000','--dump-dom',page],{maxBuffer:1<<28}).toString();
const out=path.resolve(__dirname,'../src/main/resources/assets/minehouse-menu/textures/pour');
fs.mkdirSync(out,{recursive:true});
for(const[,name,data]of dom.matchAll(/<pre id="(\w+)">data:image\/png;base64,([^<]+)<\/pre>/g)){fs.writeFileSync(path.join(out,name+'.png'),Buffer.from(data,'base64'));console.log(name)}
