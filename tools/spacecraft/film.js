// the finished film: title, drawing sheets, the recorded build at normal speed, end card.
// node film.js <folder with ss-rec-*.mp4> <picture of the finished ship> out.mp4 [crf]
const {chromium}=require('playwright'),{execFileSync:run}=require('child_process'),fs=require('fs'),path=require('path');
const [dir,ship,out,crf='26']=process.argv.slice(2),W=720,H=1600,T=fs.mkdtempSync('/tmp/film-'),here=__dirname;
const uri=f=>'data:image/png;base64,'+fs.readFileSync(f).toString('base64');
const css=`<style>*{box-sizing:border-box;margin:0}body{width:${W}px;height:${H}px;background:#11151b;color:#fff;font-family:"Noto Sans Arabic","DejaVu Sans",sans-serif;
display:flex;flex-direction:column;align-items:center;justify-content:center;gap:34px;padding:40px}h1{font-size:50px;line-height:1.35;text-align:center}p{font-size:25px;color:#b9c4d0;text-align:center;line-height:1.5}
img{max-width:100%;border-radius:14px}.s{background:#fff;padding:6px}.c{background:#1d232c;border-radius:20px;padding:20px 28px;width:100%}.c p:first-child{color:#fff;font-size:33px}</style>`;
const sheets=[[1,'مقاسات كل جزء','The size of every part'],[2,'جدول المقاطع: صفحة ومستوى لكل مقطع','Every section: its page and its plane'],[3,'القطاع الطولي','The long section'],
[4,'أماكن المحركات بالمقاسات','Where the engines go'],[13,'كل مقطع مرسوم لوحده بمقاس 1:1','Each section drawn alone, full size'],[67,'المحرك السفلي','A lower engine']];
(async()=>{
  const b=await chromium.launch(),p=await b.newPage({viewport:{width:W,height:H}}),list=[];
  const card=async(name,html,sec)=>{await p.setContent(css+html);await p.waitForTimeout(150);await p.screenshot({path:`${T}/${name}.png`});
    run('ffmpeg',['-v','error','-y','-loop','1','-t',sec,'-i',`${T}/${name}.png`,'-vf',`fade=in:0:9,fade=out:st=${sec-.3}:d=0.3,format=yuv420p`,'-r','30','-c:v','libx264','-preset','veryfast','-crf',crf,`${T}/${name}.mp4`]);list.push(`${T}/${name}.mp4`)};
  await card('a',`<img src="${uri(ship)}"><h1 dir="rtl">رسم المركبة الطائرة<br>خطوة بخطوة</h1><p>Drawing the hovering spacecraft, step by step<br>SolidSketch · Android</p>`,5);
  for(const [n,ar,en] of sheets){const f=`${T}/p${n}`;run('pdftoppm',['-r','110','-f',n,'-l',n,'-png','-singlefile',`${here}/reference.pdf`,f]);
    await card('s'+n,`<div class="c"><p dir="rtl">${ar}</p><p>${en}</p></div><img class="s" src="${uri(f+'.png')}"><p>reference.pdf · ${n} / 97</p>`,6)}
  const recs=fs.readdirSync(dir).filter(f=>/^ss-rec-.*mp4$/.test(f)).sort((a,b)=>a.localeCompare(b,'en',{numeric:true}));
  for(const r of recs){const o=`${T}/${r}`;run('ffmpeg',['-v','error','-y','-i',path.join(dir,r),'-vf',`fps=30,scale=${W}:${H}:force_original_aspect_ratio=decrease,pad=${W}:${H}:-1:-1,format=yuv420p`,'-an','-c:v','libx264','-preset','veryfast','-preset','medium','-crf',crf,o]);list.push(o)}
  await card('z',`<img src="${uri(ship)}"><h1 dir="rtl">المركبة خلصت</h1><p>The ship is finished<br>Drawn over reference.pdf inside SolidSketch</p>`,5);
  fs.writeFileSync(`${T}/l.txt`,list.map(f=>`file '${f}'`).join('\n'));run('ffmpeg',['-v','error','-y','-f','concat','-safe','0','-i',`${T}/l.txt`,'-c','copy','-movflags','+faststart',out]);
  await b.close();fs.rmSync(T,{recursive:true})})();
