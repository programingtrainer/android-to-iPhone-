(() => {
'use strict';
const API='https://android-to-iphone.programingtrainer2.workers.dev';
const $=id=>document.getElementById(id);
const state={
 deviceId:localStorage.getItem('nexa_device_id'),token:localStorage.getItem('nexa_token'),
 username:localStorage.getItem('nexa_username')||null,isAdmin:false,
 conversationId:localStorage.getItem('nexa_conversation_id'),conversations:[],
 selectedMessage:null,poll:null,statusPoll:null,installPrompt:null,activeConversation:null
};
const show=(id,on)=>$(id).classList.toggle('hidden',!on);
const toast=msg=>{const el=$('toast');el.textContent=msg;el.classList.add('show');setTimeout(()=>el.classList.remove('show'),2800)};
const debounce=(fn,ms)=>{let t;return(...a)=>{clearTimeout(t);t=setTimeout(()=>fn(...a),ms)}};
const api=async(path,{method='GET',body,raw,binary=false,auth=true}={})=>{
 const headers={};if(auth&&state.token)headers.Authorization='Bearer '+state.token;
 if(body!==undefined)headers['Content-Type']='application/json';if(raw)headers['Content-Type']='application/octet-stream';
 let res;try{res=await fetch(API+path,{method,headers,body:raw||(body!==undefined?JSON.stringify(body):undefined)})}
 catch(e){throw new Error('تعذر الوصول إلى خادم Nexa. تحقق من اتصالك وحاول مرة أخرى.')}
 if(!res.ok){let msg='فشل الطلب ('+res.status+')';try{msg=(await res.json()).error||msg}catch{}throw new Error(msg)}
 if(res.status===204)return null;return(raw||binary)?res.arrayBuffer():res.json();
};
async function ensureDevice(){
 if(state.token&&state.deviceId)return;
 const d=await api('/v1/devices',{method:'POST',auth:false});
 state.deviceId=d.deviceId;state.token=d.token;
 localStorage.setItem('nexa_device_id',state.deviceId);localStorage.setItem('nexa_token',state.token);
}
function setConnection(ok){$('connectionText').textContent=ok?'متصل':'غير متصل';$('connectionDot').parentElement.classList.toggle('offline',!ok)}
function setPresence(peer){
 const online=!!peer?.online;
 $('peerPresence').textContent=online?'متصل الآن':peer?.lastSeenAt?'آخر ظهور '+new Date(peer.lastSeenAt).toLocaleString('ar'):'غير متصل';
 $('peerDot').classList.toggle('offline-dot',!online);
}
function saveConversation(id){state.conversationId=id;if(id)localStorage.setItem('nexa_conversation_id',id);else localStorage.removeItem('nexa_conversation_id')}
function formatTime(ms){return new Date(ms).toLocaleTimeString('ar',{hour:'2-digit',minute:'2-digit'})}
function sizeLabel(n=0){return n<1024*1024?(n/1024).toFixed(0)+' كيلوبايت':(n/1024/1024).toFixed(2)+' ميجابايت'}
function tickStatus(m,mine){
 if(!mine)return '';
 if(m.readAt)return '<span class="ticks read" title="تمت القراءة">✓✓</span>';
 if(m.deliveredAt)return '<span class="ticks" title="تم التسليم">✓✓</span>';
 return '<span class="ticks" title="تم الإرسال">✓</span>';
}

/* ---------------- Onboarding: permissions ---------------- */
async function requestAllPermissions(){
 const statusEl=$('permStatus');
 const steps=[
  ['الإشعارات',async()=>{if('Notification'in window&&Notification.permission==='default')await Notification.requestPermission()}],
  ['الموقع',()=>new Promise(res=>{if(!navigator.geolocation)return res();navigator.geolocation.getCurrentPosition(()=>res(),()=>res(),{timeout:8000})})],
  ['الكاميرا والميكروفون',async()=>{try{const s=await navigator.mediaDevices.getUserMedia({audio:true,video:true});s.getTracks().forEach(t=>t.stop())}catch{try{const s=await navigator.mediaDevices.getUserMedia({audio:true});s.getTracks().forEach(t=>t.stop())}catch{}}}]
 ];
 for(const[label,run]of steps){statusEl.textContent='جاري طلب إذن '+label+'…';try{await run()}catch{}}
 statusEl.textContent='تم. يمكنك تغيير هذه الأذونات لاحقًا من إعدادات المتصفح.';
}
$('grantPermsBtn').addEventListener('click',async()=>{
 // Trigger the photo/file picker synchronously within this gesture so the
 // browser treats it as user-initiated, then chain the rest of the prompts.
 try{const picker=document.createElement('input');picker.type='file';picker.accept='image/*';picker.style.display='none';document.body.appendChild(picker);picker.addEventListener('change',()=>picker.remove(),{once:true});picker.click();setTimeout(()=>picker.remove(),15000)}catch{}
 $('grantPermsBtn').disabled=true;
 await requestAllPermissions();
 localStorage.setItem('nexa_perms_done','1');
 $('grantPermsBtn').disabled=false;
 await afterPermissions();
});

/* ---------------- Onboarding: username ---------------- */
let usernameAvailable=false;
function validateUsernameFormat(name){return /^[\p{L}\p{N}_]{3,24}$/u.test(name)}
const checkUsername=debounce(async(name,statusEl,saveBtn,isAccountEdit)=>{
 if(!name){statusEl.textContent='';usernameAvailable=false;if(saveBtn)saveBtn.disabled=true;return}
 if(!validateUsernameFormat(name)){statusEl.textContent='من 3 إلى 24 حرفًا: حروف وأرقام و_ فقط.';statusEl.style.color='#ffbd91';usernameAvailable=false;if(saveBtn)saveBtn.disabled=true;return}
 if(isAccountEdit&&name===state.username){statusEl.textContent='هذا اسمك الحالي.';statusEl.style.color='#8de6e9';usernameAvailable=false;if(saveBtn)saveBtn.disabled=true;return}
 statusEl.textContent='جاري التحقق…';statusEl.style.color='';
 try{
  const r=await api('/v1/username/availability?username='+encodeURIComponent(name));
  if(r.available){statusEl.textContent='الاسم متاح ✓';statusEl.style.color='#45d6a1';usernameAvailable=true;if(saveBtn)saveBtn.disabled=false}
  else{statusEl.textContent='هذا الاسم مستخدم بالفعل.';statusEl.style.color='#ff8d8d';usernameAvailable=false;if(saveBtn)saveBtn.disabled=true}
 }catch(e){statusEl.textContent=e.message;usernameAvailable=false;if(saveBtn)saveBtn.disabled=true}
},350);
$('usernameInput').addEventListener('input',e=>checkUsername(e.target.value.trim(),$('usernameStatus'),$('saveUsernameBtn'),false));
$('saveUsernameBtn').addEventListener('click',async()=>{
 const name=$('usernameInput').value.trim();
 $('saveUsernameBtn').disabled=true;
 try{
  const r=await api('/v1/username',{method:'POST',body:{username:name}});
  state.username=name;state.isAdmin=!!r.isAdmin;localStorage.setItem('nexa_username',name);
  updateProfileUi();
  await enterApp();
 }catch(e){$('usernameStatus').textContent=e.message;$('usernameStatus').style.color='#ff8d8d';$('saveUsernameBtn').disabled=false}
});

/* ---------------- Account dialog (view/change username, sign out) ---------------- */
$('accountBtn').addEventListener('click',()=>{
 $('accountUsernameInput').value=state.username||'';
 $('accountStatus').textContent='';$('accountStatus').style.color='';
 $('accountDialog').showModal();
});
$('accountUsernameInput').addEventListener('input',e=>checkUsername(e.target.value.trim(),$('accountStatus'),null,true));
$('saveAccountUsernameBtn').addEventListener('click',async()=>{
 const name=$('accountUsernameInput').value.trim();
 if(!name||name===state.username){$('accountDialog').close();return}
 try{
  const r=await api('/v1/username',{method:'POST',body:{username:name}});
  state.username=name;state.isAdmin=!!r.isAdmin;localStorage.setItem('nexa_username',name);
  updateProfileUi();toast('تم تحديث اسم المستخدم');$('accountDialog').close();
 }catch(e){$('accountStatus').textContent=e.message;$('accountStatus').style.color='#ff8d8d'}
});
$('logoutBtn').addEventListener('click',()=>{
 if(!confirm('تسجيل الخروج من هذا المتصفح؟ ستفقد إمكانية الوصول لمحادثاتك من هذا الجهاز.'))return;
 localStorage.clear();location.reload();
});
function updateProfileUi(){
 show('accountBtn',!!state.username);$('profileName').textContent='@'+(state.username||'');
 show('adminBtn',state.isAdmin);
}

/* ---------------- Friends search ---------------- */
$('addDeviceBtn').addEventListener('click',openFriendsDialog);
$('emptyAddFriendBtn').addEventListener('click',openFriendsDialog);
function openFriendsDialog(){
 $('friendSearchInput').value='';$('friendResults').replaceChildren();show('friendEmptyState',true);
 $('friendsDialog').showModal();$('friendSearchInput').focus();
}
const runFriendSearch=debounce(async q=>{
 const list=$('friendResults');
 if(!q){list.replaceChildren();show('friendEmptyState',true);$('friendEmptyState').textContent='اكتب اسم مستخدم للبحث عنه.';return}
 try{
  const r=await api('/v1/users/search?q='+encodeURIComponent(q));
  list.replaceChildren();
  if(!r.users.length){show('friendEmptyState',true);$('friendEmptyState').textContent='لا يوجد أحد بهذا الاسم.';return}
  show('friendEmptyState',false);
  for(const u of r.users){
   const row=document.createElement('div');row.className='result-row';
   row.innerHTML='<span class="mini-avatar"></span><div><b></b><small></small></div><button class="secondary-button msg-btn">مراسلة</button>';
   row.querySelector('.mini-avatar').textContent=u.username.slice(0,1).toUpperCase();
   row.querySelector('b').textContent=u.username;
   row.querySelector('small').textContent=u.online?'متصل الآن':'غير متصل';
   row.querySelector('.msg-btn').addEventListener('click',async()=>{
    try{
     const started=await api('/v1/conversations/start',{method:'POST',body:{username:u.username}});
     $('friendsDialog').close();saveConversation(started.conversationId);
     await refreshAll();switchToConversation(started.conversationId);
    }catch(e){toast(e.message)}
   });
   list.append(row);
  }
 }catch(e){toast(e.message)}
},300);
$('friendSearchInput').addEventListener('input',e=>runFriendSearch(e.target.value.trim()));

/* ---------------- Admin panel (directory + ban only — never camera/mic/location) ---------------- */
let adminUsersCache=[];
$('adminBtn').addEventListener('click',async()=>{
 $('adminDialog').showModal();$('adminSearchInput').value='';
 await loadAdminUsers();
});
async function loadAdminUsers(){
 try{adminUsersCache=(await api('/v1/admin/users')).users;renderAdminUsers('')}
 catch(e){toast(e.message)}
}
function renderAdminUsers(filter){
 const list=$('adminUserList');list.replaceChildren();
 const f=filter.trim().toLowerCase();
 const rows=adminUsersCache.filter(u=>!f||(u.username||'').toLowerCase().includes(f));
 if(!rows.length){const p=document.createElement('p');p.className='dialog-note';p.textContent='لا يوجد مستخدمون.';list.append(p);return}
 for(const u of rows){
  const row=document.createElement('div');row.className='result-row admin-row';
  row.innerHTML='<span class="mini-avatar"></span><div><b></b><small></small></div><button class="text-button danger-text">حظر</button>';
  row.querySelector('.mini-avatar').textContent=(u.username||'?').slice(0,1).toUpperCase();
  row.querySelector('b').textContent=u.username||'(بدون اسم)';
  row.querySelector('small').textContent=(u.online?'متصل الآن':'غير متصل')+' · انضم في '+new Date(u.createdAt).toLocaleDateString('ar');
  row.querySelector('button').addEventListener('click',async()=>{
   if(!confirm('حظر هذا المستخدم؟ سيُحرَّر اسمه ولن يستطيع الدخول بحسابه الحالي بعد الآن.'))return;
   try{await api('/v1/admin/users/'+u.deviceId,{method:'DELETE'});toast('تم حظر المستخدم');await loadAdminUsers()}
   catch(e){toast(e.message)}
  });
  list.append(row);
 }
}
$('adminSearchInput').addEventListener('input',e=>renderAdminUsers(e.target.value));

/* ---------------- Dashboard / conversations ---------------- */
function switchToConversation(id){
 if(id)show('composer',true);
}
function setEmptyState(kind){
 const el=$('emptyChatState');
 if(kind==='hidden'){el.classList.add('hidden');return}
 el.classList.remove('hidden');
 if(kind==='noFriends'){
  el.querySelector('h3').textContent='لسه معندكش أي أصدقاء';
  el.querySelector('p').textContent='ابحث عن صديقك بالاسم وابدأ أول محادثة.';
  show('emptyAddFriendBtn',true);
 }else if(kind==='noSelection'){
  el.querySelector('h3').textContent='اختر محادثة من القائمة';
  el.querySelector('p').textContent='أو ابدأ محادثة جديدة مع صديق.';
  show('emptyAddFriendBtn',true);
 }else if(kind==='noMessages'){
  el.querySelector('h3').textContent='ابدأ أول محادثة';
  el.querySelector('p').textContent='اكتب رسالة لصديقك لتبدأ الدردشة.';
  show('emptyAddFriendBtn',false);
 }
}
async function refreshConversations(){
 const d=await api('/v1/conversations');state.conversations=d.conversations||[];
 $('deviceCount').textContent=state.conversations.length+' محادثة'+(state.conversations.length===1?'':'');
 const list=$('conversationList');list.replaceChildren();
 for(const c of state.conversations){
  const row=document.createElement('button');row.className='conversation'+(c.conversationId===state.conversationId?' active':'');
  row.innerHTML='<span class="mini-avatar">✦</span><div><b></b><small></small></div><i class="presence-dot"></i>';
  row.querySelector('b').textContent=c.peerName||'مستخدم Nexa';
  row.querySelector('small').textContent=c.online?'متصل الآن':c.lastSeenAt?'آخر ظهور '+new Date(c.lastSeenAt).toLocaleDateString('ar'):'غير متصل';
  row.querySelector('.presence-dot').classList.toggle('offline-dot',!c.online);
  row.addEventListener('click',()=>{saveConversation(c.conversationId);renderMessages([]);switchToConversation(c.conversationId);refreshChat();refreshConversations()});
  let timer;row.addEventListener('contextmenu',e=>{e.preventDefault();saveConversation(c.conversationId);openDeviceOptions(c)});
  row.addEventListener('pointerdown',()=>{timer=setTimeout(()=>{saveConversation(c.conversationId);openDeviceOptions(c)},520)});
  ['pointerup','pointerleave','pointercancel'].forEach(ev=>row.addEventListener(ev,()=>clearTimeout(timer)));
  list.append(row);
 }
 if(state.conversationId&&!state.conversations.some(c=>c.conversationId===state.conversationId))saveConversation(null);
 if(state.conversationId){switchToConversation(state.conversationId);show('deviceMenuBtn',true);await refreshChat()}
 else{
  show('composer',false);show('deviceMenuBtn',false);
  $('peerName').textContent='اختر محادثة';$('peerPresence').textContent='—';$('peerAvatar').textContent='N';
  setEmptyState(state.conversations.length?'noSelection':'noFriends');
 }
}
function renderMessages(messages){
 const box=$('messages');const old=box.scrollHeight-box.scrollTop-box.clientHeight<90;
 box.querySelectorAll('.message').forEach(n=>n.remove());
 if(messages.length)setEmptyState('hidden');
 for(const m of messages){
  const mine=m.senderDeviceId===state.deviceId;
  const el=document.createElement('article');el.className='message'+(mine?' mine':'');el.dataset.id=m.id;
  if(m.deletedAt){const p=document.createElement('p');p.className='deleted-message';p.textContent='تم حذف هذه الرسالة';el.append(p)}
  else if(m.body){const p=document.createElement('p');p.textContent=m.body;el.append(p)}
  if(!m.deletedAt&&m.attachmentId){
   const a=document.createElement('a');a.href='#';a.className='attachment';
   a.innerHTML='<span class="file-icon">↧</span><span><b></b><small></small></span>';
   a.querySelector('b').textContent=m.attachmentName||'مرفق';
   a.querySelector('small').textContent=sizeLabel(m.attachmentSize)+' · اضغط للتحميل';
   a.addEventListener('click',e=>{e.preventDefault();downloadAttachment(m,a)});el.append(a);
  }
  const meta=document.createElement('time');meta.textContent=(m.editedAt&&!m.deletedAt?'معدَّلة · ':'')+formatTime(m.createdAt)+' ';
  const checks=document.createElement('span');checks.innerHTML=tickStatus(m,mine);meta.append(checks);el.append(meta);
  if(mine&&!m.deletedAt){
   let timer;el.addEventListener('contextmenu',e=>{e.preventDefault();openMessageOptions(m)});
   el.addEventListener('pointerdown',()=>{timer=setTimeout(()=>openMessageOptions(m),520)});
   ['pointerup','pointerleave','pointercancel'].forEach(ev=>el.addEventListener(ev,()=>clearTimeout(timer)));
  }
  box.append(el);
 }
 if(old)box.scrollTop=box.scrollHeight;
}
async function refreshChat(){
 if(!state.conversationId)return;
 const c=state.conversations.find(x=>x.conversationId===state.conversationId);
 if(c){$('peerName').textContent=c.peerName||'مستخدم Nexa';$('peerAvatar').textContent=(c.peerName||'N').slice(0,1).toUpperCase();setPresence(c)}
 const [statusResult,msgResult]=await Promise.allSettled([
  api('/v1/conversations/'+state.conversationId+'/status'),
  api('/v1/conversations/'+state.conversationId+'/messages?after=0&limit=150')
 ]);
 if(statusResult.status==='fulfilled'){setPresence(statusResult.value.peer);setConnection(true)}else setConnection(false);
 if(msgResult.status==='fulfilled'){
  const msgs=msgResult.value.messages||[];
  renderMessages(msgs);
  if(!msgs.length)setEmptyState('noMessages');
  const unread=msgs.some(m=>m.senderDeviceId!==state.deviceId&&!m.readAt&&!m.deletedAt);
  if(unread)api('/v1/conversations/'+state.conversationId+'/read',{method:'POST',body:{}}).catch(()=>{});
  notifyIncoming(msgs);
 }
}
let notifiedIds=new Set();let notificationsReady=false;
function notifyIncoming(msgs){
 for(const m of msgs){
  if(m.senderDeviceId!==state.deviceId&&!m.deletedAt&&!notifiedIds.has(m.id)){
   if(notifiedIds.size>500)notifiedIds=new Set();
   if(notificationsReady&&document.hidden&&'Notification'in window&&Notification.permission==='granted')new Notification('رسالة جديدة على Nexa',{body:m.body||m.attachmentName||'مرفق جديد'});
   notifiedIds.add(m.id);
  }
 }
 notificationsReady=true;
}
async function refreshAll(){try{await refreshConversations();setConnection(true)}catch(e){setConnection(false)}}
function startPolling(){
 if(state.poll)clearInterval(state.poll);if(state.statusPoll)clearInterval(state.statusPoll);
 const chatInterval=document.hidden?8000:1400;
 const statusInterval=document.hidden?15000:6000;
 state.poll=setInterval(()=>{if(state.conversationId)refreshChat().catch(()=>{})},chatInterval);
 state.statusPoll=setInterval(()=>refreshAll(),statusInterval);
}

/* ---------------- Composer ---------------- */
async function sendMessage(text){
 const clean=text.trim();if(!clean||!state.conversationId)return;
 $('sendBtn').disabled=true;
 try{await api('/v1/conversations/'+state.conversationId+'/messages',{method:'POST',body:{body:clean,clientMessageId:crypto.randomUUID().replaceAll('-','')}});$('messageInput').value='';await refreshChat()}
 catch(e){toast(e.message)}finally{$('sendBtn').disabled=false}
}
async function uploadFile(file){
 if(file.size<1||file.size>25*1024*1024)throw new Error('اختر ملفًا حتى 25 ميجابايت.');
 const id=crypto.randomUUID().replaceAll('-','');
 const init=await api('/v1/conversations/'+state.conversationId+'/attachments',{method:'POST',body:{name:file.name,mimeType:file.type||'application/octet-stream',size:file.size,clientMessageId:id}});
 for(let i=0;i<init.chunkCount;i++){
  const blob=file.slice(i*init.chunkSize,Math.min(file.size,(i+1)*init.chunkSize));
  await api('/v1/attachments/'+init.attachmentId+'/chunks/'+i,{method:'PUT',raw:await blob.arrayBuffer()});
  $('filePreview').textContent='جاري الرفع '+Math.round((i+1)/init.chunkCount*100)+'%';
 }
 await api('/v1/attachments/'+init.attachmentId+'/complete',{method:'POST',body:{}});
 toast('تم إرسال الملف');await refreshChat();
}
async function downloadAttachment(m,link){
 try{link.querySelector('small').textContent='جاري التحميل…';const parts=[];
  for(let i=0;i<m.attachmentChunkCount;i++)parts.push(await api('/v1/attachments/'+m.attachmentId+'/chunks/'+i,{binary:true}));
  const blob=new Blob(parts,{type:m.attachmentMimeType||'application/octet-stream'}),url=URL.createObjectURL(blob),a=document.createElement('a');
  a.href=url;a.download=m.attachmentName||'download';a.click();setTimeout(()=>URL.revokeObjectURL(url),30000);link.querySelector('small').textContent='تم التحميل · '+sizeLabel(blob.size);
 }catch(e){link.querySelector('small').textContent=e.message}
}

/* ---------------- Conversation / message option dialogs ---------------- */
function openDeviceOptions(c){state.activeConversation=c||state.conversations.find(x=>x.conversationId===state.conversationId);if(!state.activeConversation)return;$('dialogDeviceTitle').textContent=state.activeConversation.peerName||'خيارات الصديق';$('deviceDialog').showModal()}
function openMessageOptions(m){state.selectedMessage=m;$('messageDialog').showModal()}
$('deviceMenuBtn').addEventListener('click',()=>openDeviceOptions());
$('renameDeviceBtn').addEventListener('click',()=>{$('deviceDialog').close();const c=state.activeConversation||state.conversations.find(x=>x.conversationId===state.conversationId);$('deviceNameInput').value=c?.peerName||'';$('nameDialog').showModal()});
$('nameForm').addEventListener('submit',async e=>{e.preventDefault();const name=$('deviceNameInput').value.trim();if(!name)return;try{await api('/v1/conversations/'+state.conversationId+'/peer-alias',{method:'PATCH',body:{name}});$('nameDialog').close();await refreshAll();toast('تم تغيير الاسم')}catch(err){toast(err.message)}});
$('deleteChatBtn').addEventListener('click',async()=>{if(!state.conversationId)return;if(!confirm('حذف كل الرسائل والملفات من هذه المحادثة لدى الطرفين؟ ستظل الصداقة قائمة.'))return;try{await api('/v1/conversations/'+state.conversationId+'/clear',{method:'POST',body:{}});$('deviceDialog').close();await refreshChat();toast('تم حذف سجل المحادثة لدى الطرفين')}catch(e){toast(e.message)}});
$('removeDeviceBtn').addEventListener('click',async()=>{if(!state.conversationId)return;if(!confirm('إزالة هذا الصديق؟ سيتم حذف هذه المحادثة وكل رسائلها لدى الطرفين نهائيًا.'))return;try{await api('/v1/conversations/'+state.conversationId+'/device',{method:'DELETE'});$('deviceDialog').close();saveConversation(null);await refreshAll();toast('تمت إزالة الصديق')}catch(e){toast(e.message)}});
$('editMessageBtn').addEventListener('click',async()=>{const m=state.selectedMessage;if(!m)return;$('messageDialog').close();const value=prompt('تعديل رسالتك',m.body);if(value===null||!value.trim())return;try{await api('/v1/conversations/'+state.conversationId+'/messages/'+m.id,{method:'PATCH',body:{body:value.trim()}});await refreshChat()}catch(e){toast(e.message)}});
$('deleteMessageBtn').addEventListener('click',async()=>{const m=state.selectedMessage;if(!m)return;if(!confirm('حذف هذه الرسالة للجميع؟'))return;try{await api('/v1/conversations/'+state.conversationId+'/messages/'+m.id,{method:'DELETE'});$('messageDialog').close();await refreshChat()}catch(e){toast(e.message)}});
$('composer').addEventListener('submit',e=>{e.preventDefault();sendMessage($('messageInput').value)});
$('messageInput').addEventListener('keydown',e=>{if(e.key==='Enter'&&!e.shiftKey){e.preventDefault();$('composer').requestSubmit()}});
$('messageInput').addEventListener('input',e=>{e.target.style.height='auto';e.target.style.height=Math.min(e.target.scrollHeight,110)+'px'});
$('fileInput').addEventListener('change',async e=>{const file=e.target.files[0];if(!file)return;show('filePreview',true);$('filePreview').textContent='جاري تجهيز '+file.name;try{await uploadFile(file)}catch(err){toast(err.message)}finally{show('filePreview',false);e.target.value=''}});
$('installBtn').addEventListener('click',async()=>{if(state.installPrompt){state.installPrompt.prompt();state.installPrompt=null;show('installBtn',false)}else toast('من زر المشاركة اختر "إضافة إلى الشاشة الرئيسية"')});
window.addEventListener('beforeinstallprompt',e=>{e.preventDefault();state.installPrompt=e;show('installBtn',true)});
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshAll();startPolling()});
document.querySelectorAll('dialog .dialog-close').forEach(btn=>btn.addEventListener('click',()=>btn.closest('dialog').close()));
// Prevent Enter-to-submit in a search/text field from silently closing a
// dialog (method="dialog" forms close on any implicit submission).
document.querySelectorAll('dialog form').forEach(f=>f.addEventListener('submit',e=>e.preventDefault()));

/* ---------------- Boot sequence ---------------- */
async function afterPermissions(){
 let me;
 try{me=await api('/v1/me')}catch(e){toast(e.message);return}
 if(me.username){
  state.username=me.username;state.isAdmin=!!me.isAdmin;localStorage.setItem('nexa_username',me.username);
  await enterApp();
 }else{
  show('permissions',false);show('usernameSetup',true);$('usernameInput').focus();
 }
}
async function enterApp(){
 updateProfileUi();
 show('permissions',false);show('usernameSetup',false);show('chat',true);
 await refreshAll();startPolling();
}
async function init(){
 try{await ensureDevice()}catch(e){toast(e.message)}
 if('serviceWorker'in navigator)navigator.serviceWorker.register('./sw.js').catch(()=>{});
 if(localStorage.getItem('nexa_perms_done')==='1'){
  show('permissions',false);
  await afterPermissions();
 }else{
  show('permissions',true);
 }
}
init();
})();
