(() => {
if(window.__revHubReelsUiLoaded)return;window.__revHubReelsUiLoaded=true;
const $=id=>document.getElementById(id),rates=[0.25,0.5,0.75,1,1.25,1.5,1.75,2];
const style=document.createElement('style');
style.textContent=`
#revision.reel-immersive{position:fixed;inset:0;z-index:100;display:block!important;background:#03050a;padding:env(safe-area-inset-top) 0 env(safe-area-inset-bottom);overflow:hidden}
#revision.reel-immersive>*:not(.reel-layout){display:none!important}
#revision.reel-immersive .reel-layout{position:absolute;inset:0;width:100%;height:100%;min-height:0;max-width:none;margin:0;gap:0}
#revision.reel-immersive .reelbox{position:absolute;inset:0;width:100%;height:100%;border:0;border-radius:0;background:#000}
#revision.reel-immersive .reelbox video{width:100%;height:100%;max-height:none;object-fit:contain;background:#000}
#revision.reel-immersive .reel-rail{position:absolute;z-index:6;right:max(9px,env(safe-area-inset-right));bottom:100px;width:56px;padding:8px 4px;border-radius:20px;background:linear-gradient(180deg,transparent,rgba(0,0,0,.18));gap:15px}
#revision.reel-immersive .reel-rail button{min-width:46px;padding:4px 2px;border:0!important;border-radius:0;background:transparent!important;box-shadow:none!important;backdrop-filter:none!important;-webkit-backdrop-filter:none!important;color:#fff;text-shadow:0 1px 4px #000}
#revision.reel-immersive .reel-rail button{position:relative;overflow:hidden;isolation:isolate}#revision.reel-immersive .reel-rail button>*{position:relative;z-index:1}#revision.reel-immersive .reel-rail button.active{background:transparent!important;border:0!important;color:#fff}#revision.reel-immersive .reel-rail button.active::before{content:'';position:absolute;z-index:0;inset:0;background:radial-gradient(circle at center,rgba(34,197,94,.96) 0%,rgba(34,197,94,.78) 68%,rgba(34,197,94,.7) 100%);transform:scale(0);animation:rhReelSelectedFill .42s cubic-bezier(.2,.8,.2,1) forwards;border-radius:inherit}@keyframes rhReelSelectedFill{to{transform:scale(1)}}
#revision.reel-immersive .reel-rail button small{color:#fff;font-size:10px}
#revision.reel-immersive .reel-avatar{display:none}
#revision.reel-immersive .reel-seek{left:0;right:0;bottom:env(safe-area-inset-bottom);height:26px;padding:0 8px;border:0;border-radius:0;background:transparent;backdrop-filter:none;display:flex;align-items:center;gap:6px;color:#fff;text-shadow:0 1px 4px #000}
.rh-reel-seek-more{display:none!important}
.rh-speed-pop{display:none!important}
.rh-speed-pop input{width:100%;accent-color:#f472b6}
.rh-speed-labels{display:flex;justify-content:space-between;gap:2px;margin-top:8px;font-size:10px;color:#dbe2ef}
.rh-speed-current{text-align:center;font-weight:800;font-size:18px;margin:0 0 7px;color:#f9a8d4}
.rh-reel-exit{position:absolute;z-index:8;top:max(14px,env(safe-area-inset-top));left:14px;width:42px;height:42px;padding:0;border-radius:14px;background:rgba(20,24,34,.42)!important;border:1px solid rgba(255,255,255,.25)!important;color:#fff;backdrop-filter:blur(12px)}.rh-reel-play{position:absolute;z-index:5;left:50%;top:50%;transform:translate(-50%,-50%);width:58px;height:58px;border-radius:50%;background:rgba(20,24,34,.34)!important;border:1px solid rgba(255,255,255,.32)!important;color:#fff;backdrop-filter:blur(12px);opacity:0;pointer-events:none;transition:opacity .22s ease}
#revision.reel-immersive .rh-reel-play[data-visible="true"]{opacity:1;pointer-events:auto}
.rh-reel-dialog-backdrop{position:fixed;inset:0;z-index:10020;display:grid;place-items:center;padding:16px;background:rgba(5,9,18,.78);backdrop-filter:blur(8px)}
.rh-reel-dialog{width:min(520px,100%);max-height:90dvh;overflow:auto;padding:22px;border:1px solid rgba(255,255,255,.65);border-radius:22px;background:linear-gradient(125deg,#f4e2f4,#d8eff0 56%,#cbd8ff);color:#172033;box-shadow:0 24px 80px #0007}
.rh-reel-dialog h3{margin:0 0 8px;color:#172033}.rh-reel-dialog p{color:#475569}
.rh-reel-dialog select,.rh-reel-dialog input{width:100%;padding:12px;border:1px solid #cbd5e1;border-radius:12px;background:#fff;color:#172033;margin:6px 0 12px}
.rh-reel-dialog .rh-reel-actions{display:flex;justify-content:flex-end;gap:9px;flex-wrap:wrap;margin-top:12px}
.rh-reel-dialog button.secondary{color:#172033;background:#ffffffd9;border:1px solid #94a3b8}
@media(max-width:430px){#revision.reel-immersive .reel-rail{right:5px;width:51px;bottom:94px;gap:11px}#revision.reel-immersive .reel-rail button{min-width:43px;font-size:23px}#revision.reel-immersive .reel-seek{left:0;right:0}}
`;
document.head.append(style);
function dlg(html){document.querySelector('.rh-reel-dialog-backdrop')?.remove();const l=document.createElement('div');l.className='rh-reel-dialog-backdrop';l.innerHTML='<section class="rh-reel-dialog" role="dialog" aria-modal="true">'+html+'</section>';document.body.append(l);l.addEventListener('click',e=>{if(e.target===l)l.remove()});return l}
function reelNow(){return typeof filteredReels==='function'?filteredReels()[revIndex]:null}
function tm(t){return Number.isFinite(t)?Math.floor(t/60)+':'+String(Math.floor(t%60)).padStart(2,'0'):'0:00'}
let bindController=null;
function bind(){
if(bindController)bindController.abort();bindController=new AbortController();const bindSignal=bindController.signal;
const v=$('activeReelVideo'),seek=$('reelSeekSlider'),box=$('reelBox'),section=$('revision');if(!box||!section)return;if(!v||!seek){section.classList.remove('reel-immersive');return;}
v.removeAttribute('controls');v.setAttribute('playsinline','');
let exit=$('rhReelExit');if(!exit){exit=document.createElement('button');exit.id='rhReelExit';exit.type='button';exit.className='rh-reel-exit';exit.textContent='×';exit.setAttribute('aria-label','Exit full-screen reel');box.append(exit)}exit.onclick=()=>section.classList.remove('reel-immersive');
let play=$('rhReelPlayToggle');if(!play){play=document.createElement('button');play.id='rhReelPlayToggle';play.type='button';play.className='rh-reel-play';play.textContent='▶';play.setAttribute('aria-label','Play or pause');box.append(play)}
let hidePlayTimer;const flashPlay=()=>{play.dataset.visible='true';clearTimeout(hidePlayTimer);hidePlayTimer=setTimeout(()=>{play.dataset.visible='false'},1600)};
play.onclick=()=>{flashPlay();if(v.paused)v.play().catch(()=>{});else v.pause()};
v.onclick=()=>{flashPlay();if(v.paused)v.play().catch(()=>{});else v.pause()};
const sync=()=>{if(v.duration&&Number.isFinite(v.duration)){seek.value=String(Math.round(v.currentTime/v.duration*1000));$('reelCurrentTime').textContent=tm(v.currentTime);$('reelDuration').textContent=tm(v.duration)}play.textContent=v.paused?'▶':'Ⅱ';v.dataset.playing=String(!v.paused)};
['loadedmetadata','timeupdate','durationchange'].forEach(ev=>v.addEventListener(ev,sync,{signal:bindSignal}));
['play','pause'].forEach(ev=>v.addEventListener(ev,()=>{sync();flashPlay()},{signal:bindSignal}));
if(v.paused)flashPlay();else play.dataset.visible='false';
const more=$('railMore');if(more)more.onclick=()=>{const r=reelNow();if(!r)return;const current=$('activeReelVideo')?.playbackRate||1;const l=dlg('<h3>Reel options</h3><p>Adjust playback and manage this reel.</p><label>Playback speed <strong id="rhSpeedCurrent">'+current+'×</strong><input id="rhSpeedSlider" type="range" min="0" max="7" step="1" value="'+Math.max(0,rates.indexOf(current))+'"><div class="rh-speed-labels">'+rates.map(x=>'<span>'+x+'×</span>').join('')+'</div></label><label>Reel title<input id="rhReelRename" type="text"></label><div class="rh-reel-actions"><button class="secondary" id="rhReelClearNote">Clear study note</button><button class="secondary" id="rhReelCancel">Close</button><button id="rhReelRenameSave">Save title</button></div>');const video=$('activeReelVideo'),speed=l.querySelector('#rhSpeedSlider'),speedLabel=l.querySelector('#rhSpeedCurrent');l.querySelector('#rhReelRename').value=r.name||'';speed.oninput=()=>{const rate=rates[Math.max(0,Math.min(7,Number(speed.value)))];if(video)video.playbackRate=rate;speedLabel.textContent=rate+'×'};l.querySelector('#rhReelClearNote').onclick=()=>{r.note='';save();toast('Study note cleared')};l.querySelector('#rhReelCancel').onclick=()=>l.remove();l.querySelector('#rhReelRenameSave').onclick=()=>{const x=l.querySelector('#rhReelRename').value.trim();if(x){r.name=x;save();$('reelTitle').textContent=x+' · '+r.subject;toast('Reel title updated')}l.remove()}};
const saveBtn=$('railSave');if(saveBtn)saveBtn.onclick=()=>{const r=reelNow();if(!r){toast('Open a reel before saving it.');return}const l=dlg('<h3>Save reel to a subject</h3><p>Choose an existing folder or create a new one. Saving is available at any time.</p><label>Subject folder<select id="rhReelFolder"></select></label><label>Or create a folder<input id="rhNewReelFolder" type="text" placeholder="Enter a new folder name"></label><div class="rh-reel-actions"><button class="secondary" id="rhSaveCancel">Cancel</button><button id="rhSaveConfirm">Save reel</button></div>');const sel=l.querySelector('#rhReelFolder'),fresh=l.querySelector('#rhNewReelFolder');const fill=()=>{sel.innerHTML='';(data.subjects||[]).forEach(n=>{const o=document.createElement('option');o.value=n;o.textContent=n;sel.append(o)});sel.value=r.subject||data.subjects[0]||''};fill();l.querySelector('#rhSaveCancel').onclick=()=>l.remove();l.querySelector('#rhSaveConfirm').onclick=()=>{const subject=fresh.value.trim()||sel.value;if(!subject){toast('Enter or select a subject folder.');return}if(!Array.isArray(data.subjects))data.subjects=[];if(!data.subjects.includes(subject))data.subjects.push(subject);r.subject=subject;r.saved=true;save();renderLibrary();renderRevision();toast('Saved in '+subject);l.remove()}};
const wrap=seek.closest('.reel-seek');if(wrap){wrap.querySelector('.rh-reel-seek-more')?.remove();wrap.querySelector('.rh-speed-pop')?.remove()}
section.classList.add('reel-immersive');$('railDone')?.classList.toggle('active',!!reelNow()?.revised);$('railSave')?.classList.toggle('active',!!reelNow()?.saved)
}
const original=renderRevision;renderRevision=async function(){await original();bind()};
const oldStatus=setReelStatus;setReelStatus=function(done){oldStatus(done);const r=reelNow();if(r){r.revised=done;r.registry=done?'done':'revise';save();$('railDone')?.classList.toggle('active',done)}};
const oldShow=show;show=function(page){if(page!=='revision')$('revision')?.classList.remove('reel-immersive');oldShow(page);if(page==='revision')setTimeout(bind,0)};
})();
