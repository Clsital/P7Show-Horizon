const fs = require('fs'), { spawn } = require('child_process');
const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe', [
  '--headless=new', '--remote-debugging-pipe',
  '--user-data-dir=' + process.cwd() + '/look/chrome-231',
  '--allow-file-access-from-files', '--enable-unsafe-swiftshader', '--use-angle=swiftshader',
  '--no-first-run', '--disable-background-networking', 'about:blank'
], { stdio: ['ignore', 'ignore', 'ignore', 'pipe', 'pipe'], windowsHide: true });

const errors=[], assert=require('node:assert/strict');
let buf = '', id = 0, sid, pending = {};
chrome.stdio[4].setEncoding('utf8').on('data', d => {
  let l = (buf + d).split('\0'); buf = l.pop();
  for (const x of l) {
    const m = JSON.parse(x);
    if (m.id) pending[m.id](m.result || m.error);
    if (m.method === 'Runtime.exceptionThrown') errors.push(m.params.exceptionDetails.text + m.params.exceptionDetails.exception?.description);
    if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') errors.push(m.params.args[0].value);
  }
});
const send = (m, p = {}) => new Promise(r => { pending[++id] = r; chrome.stdio[3].write(JSON.stringify({ id, method: m, params: p, sessionId: sid }) + '\0'); });
const wait = ms => new Promise(r => setTimeout(r, ms));
const ev = async e => (await send('Runtime.evaluate', { expression: e, returnByValue: true })).result?.value;

(async () => {
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
  sid = (await send('Target.attachToTarget', { targetId, flatten: true })).sessionId;
  await send('Runtime.enable');
  await send('Network.enable');
  await send('Network.setBlockedURLs',{urls:['http://*','https://*']});
  const size=(width,height)=>send('Emulation.setDeviceMetricsOverride',{width,height,screenWidth:2400,screenHeight:1200,deviceScaleFactor:1,mobile:false});
  const click=sel=>ev('document.querySelector('+JSON.stringify(sel)+').click()');
  const shot=async (name,delay=3400)=>{
    await wait(delay);
    const info=await ev('[document.body.className, __p7.camera.position.toArray().map(v=>v.toFixed(2)),document.querySelector("#gears .selected")?.textContent, rangeBattPct.textContent, rangeKmVal.textContent]');
    console.log(name,info,errors.slice(0,2));
    const pic=await send('Page.captureScreenshot',{format:'jpeg',quality:92});
    fs.writeFileSync('look/231-'+name+'.jpg',Buffer.from(pic.data,'base64'));
    return info;
  };
  await size(1028,708);
  await send('Page.navigate',{url:require('url').pathToFileURL(process.cwd()+'/app/src/main/assets/index.html').href});
  for(let i=0;i<70 && !await ev('!!window.__p7?.model');i++)await wait(500);
  assert(await ev('!!window.__p7?.model'),JSON.stringify(errors.slice(0,4)));
  await ev('document.getElementById("aboutOverlay").style.display="none";document.getElementById("p7wxPv_clear")?.click()');
  await ev('window.__adbSnapshot={gear:4,soc:76,rangeWltp:388,ts:Date.now(),chargeStatus:0,bonnet:1};setInterval(()=>__adbSnapshot.ts=Date.now(),350)');
  const sky=name=>click('#drawerSceneWrap [data-key='+name+']');
  await sky('daylight');
  if(await ev('__p7MusicPlayerOn'))await click('#drawerMusicPlayerBtn');
  assert(await ev('document.body.classList.contains("music-off")'));
  const home=await shot('park');
  assert(!home[0].includes('split-full'));
  await click('#doorBtn_hood');
  const hood=await shot('hood');
  assert(await ev('doorBtn_hood.classList.contains("on")'));
  assert(await ev('Math.abs(__p7.model.getObjectByName("hinge_hood").rotation.x - 40*Math.PI/180)<0.00001'));
  await click('#doorBtn_hood');
  await wait(3600);
  await click('#doorBtn_trunk');
  await shot('trunk');
  await click('#doorBtn_trunk');
  const closed=await shot('closed');
  assert(await ev('["hood","trunk"].every(k=>Math.abs(__p7.model.getObjectByName("hinge_"+k).rotation.x)<0.00001)'));
  assert.deepEqual(closed[1],home[1]);
  assert(+hood[1][1]>+home[1][1]);
  assert.equal(await ev('document.querySelectorAll("#quickEntryRow button").length'),5);
  assert.equal(await ev('document.querySelectorAll("#wheelTrimRow button").length'),2);
  const trim=await ev('wheelTrimPicker.value');
  await click('#wheelSwitchBtn');
  assert.notEqual(await ev('wheelTrimPicker.value'),trim);
  await click('#wheelSwitchBtn');
  assert.equal(await ev('wheelTrimPicker.value'),trim);
  await click('#entryVehicleBtn');
  await wait(1200);
  assert(await ev('getComputedStyle(vehiclePage).display==="flex" && typeof toggleTpms==="function"'));
  await click('#entryVehicleBtn');
  await wait(900);
  assert(await ev('document.getElementById("drawer").style.pointerEvents==="none"'));
  for (const side of ['front_left','front_right']) {
    await click('#doorBtn_'+side);
    await wait(1800);
    assert(await ev('Math.abs(__p7.model.getObjectByName("hinge_'+side+'").rotation.y)>1'));
    await click('#doorBtn_'+side);
    await wait(1800);
    assert(await ev('Math.abs(__p7.model.getObjectByName("hinge_'+side+'").rotation.y)<0.00001'));
  }
  console.log('Doors, wheels and vehicle panel passed');
  if(process.argv.includes('--short'))return;
  await ev('setWin(0,1)');
  await wait(1400);
  assert(await ev('Math.abs(__p7.model.getObjectByName("window_front_left").position.y+0.389)<0.00001'));
  await ev('setWin(0,0)');
  for(const [code,letter] of [[3,'R'],[2,'N'],[1,'D'],[4,'P']]){
    await ev('__adbSnapshot.gear='+code);
    await wait(code===1||code===4?3800:1200);
    const gear=await ev('document.querySelector("#gears .selected")?.textContent');
    console.log('gear',code,gear);assert.equal(gear,letter);
    if(code===3 || code===2) {
      await click('#drawerChargeModeBtn');
      assert(await ev('!document.body.classList.contains("charge-scene")'));
    }
    if(code===1){
      await click('#previewSrMockBtn');
      assert(await ev('__SR.isOpen() && __SR.getSource()==="mock"'));
      await shot('drive',1600);
      await click('#previewSrMockBtn');
    }
  }
  await ev('Object.assign(__adbSnapshot,{chargeStatus:2,obcVolt:392,obcCur:155,dccsCurr:155})');
  await shot('charge',4300);
  assert(await ev('document.body.classList.contains("charge-scene")'));
  await ev('Object.assign(__adbSnapshot,{chargeStatus:0,dccsCurr:0,obcCur:0})');
  await wait(4000);
  assert(await ev('!document.body.classList.contains("charge-scene")'));
  for(const [key,w,h] of [['morning',800,990],['twilight',1440,990],['night',2400,1200]]){
    await size(w,h);await sky(key);const info=await shot(key,4200);
    assert.equal(info[0].includes('split-13'),w===800);
    assert.equal(info[0].includes('split-full'),w===2400);
    assert(await ev('document.body.classList.contains("sky-'+key+'")'));
  }
  await size(1440,990);
  for(const sel of ['#entryToggleBtn','#drawerMusicPlayerBtn']){
    const state=sel==='#entryToggleBtn'?'entryToggleBtn.ariaExpanded':'window.__p7MusicPlayerOn';
    const old=await ev(state);
    await click(sel);await wait(600);assert.notEqual(await ev(state),old);
    await click(sel);await wait(600);assert.equal(await ev(state),old);
  }
  await click('#entrySettingsBtn');await shot('settings',1300);
  console.log(await ev('[document.querySelectorAll("#quickEntryRow button").length,document.querySelectorAll("#wheelTrimRow button").length,drawer.getBoundingClientRect().right]'));
  assert.equal(errors.length,0);
})().catch(e=>{console.error(e,errors.slice(0,4));process.exitCode=1}).finally(()=>send('Browser.close'));

