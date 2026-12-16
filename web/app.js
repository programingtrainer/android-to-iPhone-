(() => {
'use strict';
const API='https://android-to-iphone.programingtrainer2.workers.dev';
const $=id=>document.getElementById(id);
const state={
 deviceId:localStorage.getItem('nexa_device_id'),token:localStorage.getItem('nexa_token'),
 conversationId:localStorage.getItem('nexa_conversation_id'),conversations:[],
 selectedMessage:null,poll:null,statusPoll:null,installPrompt:null,seen:new Set(),createdCode:null
};
const show=(id,on)=>$(id).classList.toggle('hidden',!on);
const toast=msg=>{const el=$('toast');el.textContent=msg;el.classList.add('show');setTimeout(()=>el.classList.remove('show'),2800)};
const feedback=msg=>$('pairFeedback').textContent=msg;
const api=async(path,{method='GET',body,raw,binary=false,auth=true}={})=>{
 const headers={};if(auth&&state.token)headers.Authorization='Bearer '+state.token;
 if(body!==undefined)headers['Content-Type']='application/json';if(raw)headers['Content-Type']='application/octet-stream';
 let res;try{res=await fetch(API+path,{method,headers,body:raw||(body!==undefined?JSON.stringify(body):undefined)})}
 catch(e){throw new Error('Could not reach Nexa server. Check your connection and try again.')}
 if(!res.ok){let msg='Request failed ('+res.status+')';try{msg=(await res.json()).error||msg}catch{}throw new Error(msg)}
 if(res.status===204)return null;return(raw||binary)?res.arrayBuffer():res.json();
};
async function ensureDevice(){
 if(state.token&&state.deviceId)return;
 const d=await api('/v1/devices',{method:'POST',auth:false});
 state.deviceId=d.deviceId;state.token=d.token;
 localStorage.setItem('nexa_device_id',state.deviceId);localStorage.setItem('nexa_token',state.token);
}
function setConnection(ok){$('connectionText').textContent=ok?'Connected':'Offline';$('connectionDot').parentElement.classList.toggle('offline',!ok)}
function setPresence(peer){
 const online=!!peer?.online;
 $('peerPresence').textContent=online?'Online':peer?.lastSeenAt?'Last seen '+new Date(peer.lastSeenAt).toLocaleString():'Offline';
 $('peerDot').classList.toggle('offline-dot',!online);
}
function switchView(view){show('welcome',view==='pair');show('chat',view==='chat');show('logoutBtn',!!state.token)}
function saveConversation(id){state.conversationId=id;if(id)localStorage.setItem('nexa_conversation_id',id);else localStorage.removeItem('nexa_conversation_id')}
function formatTime(ms){return new Date(ms).toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'})}
function tickStatus(m,mine){
 if(!mine)return '';
 if(m.readAt)return '<span class="ticks read" title="Read">✓✓</span>';
 if(m.deliveredAt)return '<span class="ticks" title="Delivered">✓✓</span>';
 return '<span class="ticks" title="Sent">✓</span>';
}
function renderMessages(messages){
 const box=$('messages');const old=box.scrollHeight-box.scrollTop-box.clientHeight<90;
 box.replaceChildren();
 if(!messages.length){const empty=document.createElement('div');empty.className='empty-chat';empty.innerHTML='<div class="empty-symbol">✧</div><h3>Your conversation starts here</h3><p>Send a message from either device to get started.</p>';box.append(empty);return}
 for(const m of messages){
  const mine=m.senderDeviceId===state.deviceId;
  const el=document.createElement('article');el.className='message'+(mine?' mine':'');el.dataset.id=m.id;
  if(m.deletedAt){const p=document.createElement('p');p.className='deleted-message';p.textContent='This message was deleted';el.append(p)}
  else if(m.body){const p=document.createElement('p');p.textContent=m.body;el.append(p)}
  if(!m.deletedAt&&m.attachmentId){
   const a=document.createElement('a');a.href='#';a.className='attachment';
   a.innerHTML='<span class="file-icon">↧</span><span><b></b><small></small></span>';
   a.querySelector('b').textContent=m.attachmentName||'Attachment';
   a.querySelector('small').textContent=sizeLabel(m.attachmentSize)+' · Tap to download';
   a.addEventListener('click',e=>{e.preventDefault();downloadAttachment(m,a)});el.append(a);
  }
  const meta=document.createElement('time');meta.textContent=(m.editedAt&&!m.deletedAt?'Edited · ':'')+formatTime(m.createdAt)+' ';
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
function sizeLabel(n=0){return n<1024*1024?(n/1024).toFixed(0)+' KB':(n/1024/1024).toFixed(2)+' MB'}
async function refreshConversations(){
 const d=await api('/v1/conversations');state.conversations=d.conversations||[];
 $('deviceCount').textContent=state.conversations.length+' paired device'+(state.conversations.length===1?'':'s');
 const list=$('conversationList');list.replaceChildren();
 for(const c of state.conversations){
  const row=document.createElement('button');row.className='conversation'+(c.conversationId===state.conversationId?' active':'');
  row.innerHTML='<span class="mini-avatar">✦</span><div><b></b><small></small></div><i class="presence-dot"></i>';
  row.querySelector('b').textContent=c.peerName||'Nexa device';
  row.querySelector('small').textContent=c.online?'Online':c.lastSeenAt?'Last seen '+new Date(c.lastSeenAt).toLocaleDateString():'Offline';
  row.querySelector('.presence-dot').classList.toggle('offline-dot',!c.online);
  row.addEventListener('click',()=>{saveConversation(c.conversationId);state.seen.clear();renderMessages([]);switchView('chat');refreshChat();refreshConversations()});
  let timer;row.addEventListener('contextmenu',e=>{e.preventDefault();saveConversation(c.conversationId);openDeviceOptions(c)});
  row.addEventListener('pointerdown',()=>{timer=setTimeout(()=>{saveConversation(c.conversationId);openDeviceOptions(c)},520)});
  ['pointerup','pointerleave','pointercancel'].forEach(ev=>row.addEventListener(ev,()=>clearTimeout(timer)));
  list.append(row);
 }
 if(!state.conversationId&&state.conversations.length)saveConversation(state.conversations[0].conversationId);
 if(state.conversationId&&!state.conversations.some(c=>c.conversationId===state.conversationId))saveConversation(state.conversations[0]?.conversationId||null);
 if(state.conversations.length&&state.conversationId){switchView('chat');await refreshChat()}
 else if(!state.createdCode){switchView('pair')}
}
async function refreshChat(){
 if(!state.conversationId)return;
 const c=state.conversations.find(x=>x.conversationId===state.conversationId);
 if(c){$('peerName').textContent=c.peerName||'Nexa device';$('peerAvatar').textContent=(c.peerName||'N').slice(0,1).toUpperCase();setPresence(c)}
 const [statusResult,msgResult]=await Promise.allSettled([
  api('/v1/conversations/'+state.conversationId+'/status'),
  api('/v1/conversations/'+state.conversationId+'/messages?after=0&limit=100')
 ]);
 if(statusResult.status==='fulfilled'){setPresence(statusResult.value.peer);setConnection(true)}else setConnection(false);
 if(msgResult.status==='fulfilled'){
  const msgs=msgResult.value.messages||[];
  renderMessages(msgs);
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
   if(notificationsReady&&document.hidden&&'Notification'in window&&Notification.permission==='granted')new Notification('New message on Nexa',{body:m.body||m.attachmentName||'New attachment'});
   notifiedIds.add(m.id);
  }
 }
 notificationsReady=true;
}
async function refreshAll(){try{await ensureDevice();await refreshConversations();setConnection(true)}catch(e){setConnection(false)}}
async function startPolling(){
 if(state.poll)clearInterval(state.poll);if(state.statusPoll)clearInterval(state.statusPoll);
 const chatInterval=document.hidden?8000:1400;
 const statusInterval=document.hidden?15000:6000;
 state.poll=setInterval(()=>{if(state.conversationId)refreshChat().catch(()=>{})},chatInterval);
 state.statusPoll=setInterval(()=>refreshAll(),statusInterval);
}
async function createCode(){
 const b=$('createCodeBtn');b.disabled=true;feedback('');
 try{await ensureDevice();const d=await api('/v1/pairing-codes',{method:'POST'});state.createdCode=d.code;
 $('codeValue').textContent=d.code;show('generatedCode',true);
 let remaining=Math.max(0,Math.floor((d.expiresAt-Date.now())/1000));
 const timer=setInterval(()=>{remaining=Math.max(0,Math.floor((d.expiresAt-Date.now())/1000));$('countdown').textContent=String(Math.floor(remaining/60)).padStart(2,'0')+':'+String(remaining%60).padStart(2,'0');if(!remaining){clearInterval(timer);feedback('Code expired. Create a new one.')}},500);
 const poll=setInterval(async()=>{try{const s=await api('/v1/pairing-codes/status?code='+encodeURIComponent(d.code));if(s.status==='paired'&&s.conversationId){clearInterval(poll);saveConversation(s.conversationId);state.createdCode=null;await refreshAll();toast('Device connected successfully')}}catch{}},1500);
 feedback('Waiting for your other device…');
 }catch(e){feedback(e.message)}finally{b.disabled=false}
}
async function claimCode(){
 const code=$('pairCode').value.replace(/\D/g,'');if(!/^\d{6}$/.test(code)){feedback('Enter the 6-digit code.');return}
 const b=$('claimBtn');b.disabled=true;feedback('');
 try{await ensureDevice();const d=await api('/v1/pairing-codes/claim',{method:'POST',body:{code}});saveConversation(d.conversationId);state.createdCode=null;await refreshAll();toast('Connected successfully')}
 catch(e){feedback(e.message)}finally{b.disabled=false}
}
async function sendMessage(text){
 const clean=text.trim();if(!clean||!state.conversationId)return;
 $('sendBtn').disabled=true;
 try{await api('/v1/conversations/'+state.conversationId+'/messages',{method:'POST',body:{body:clean,clientMessageId:crypto.randomUUID().replaceAll('-','')}});$('messageInput').value='';await refreshChat()}
 catch(e){toast(e.message)}finally{$('sendBtn').disabled=false}
}
async function uploadFile(file){
 if(file.size<1||file.size>25*1024*1024)throw new Error('Choose a file up to 25 MB.');
 const id=crypto.randomUUID().replaceAll('-','');
 const init=await api('/v1/conversations/'+state.conversationId+'/attachments',{method:'POST',body:{name:file.name,mimeType:file.type||'application/octet-stream',size:file.size,clientMessageId:id}});
 for(let i=0;i<init.chunkCount;i++){
  const blob=file.slice(i*init.chunkSize,Math.min(file.size,(i+1)*init.chunkSize));
  await api('/v1/attachments/'+init.attachmentId+'/chunks/'+i,{method:'PUT',raw:await blob.arrayBuffer()});
  $('filePreview').textContent='Uploading '+Math.round((i+1)/init.chunkCount*100)+'%';
 }
 await api('/v1/attachments/'+init.attachmentId+'/complete',{method:'POST',body:{}});
 toast('File sent');await refreshChat();
}
async function downloadAttachment(m,link){
 try{link.querySelector('small').textContent='Downloading…';const parts=[];
  for(let i=0;i<m.attachmentChunkCount;i++)parts.push(await api('/v1/attachments/'+m.attachmentId+'/chunks/'+i,{binary:true}));
  const blob=new Blob(parts,{type:m.attachmentMimeType||'application/octet-stream'}),url=URL.createObjectURL(blob),a=document.createElement('a');
  a.href=url;a.download=m.attachmentName||'download';a.click();setTimeout(()=>URL.revokeObjectURL(url),30000);link.querySelector('small').textContent='Downloaded · '+sizeLabel(blob.size);
 }catch(e){link.querySelector('small').textContent=e.message}
}
let activeConversation=null;
function openDeviceOptions(c){activeConversation=c||state.conversations.find(x=>x.conversationId===state.conversationId);if(!activeConversation)return;$('dialogDeviceTitle').textContent=activeConversation.peerName||'Device options';$('deviceDialog').showModal()}
function openMessageOptions(m){state.selectedMessage=m;$('messageDialog').showModal()}
$('deviceMenuBtn').addEventListener('click',()=>openDeviceOptions());
$('renameDeviceBtn').addEventListener('click',()=>{$('deviceDialog').close();const c=activeConversation||state.conversations.find(x=>x.conversationId===state.conversationId);$('deviceNameInput').value=c?.peerName||'';$('nameDialog').showModal()});
$('nameForm').addEventListener('submit',async e=>{e.preventDefault();const name=$('deviceNameInput').value.trim();if(!name)return;try{await api('/v1/conversations/'+state.conversationId+'/peer-alias',{method:'PATCH',body:{name}});$('nameDialog').close();await refreshAll();toast('Device renamed')}catch(err){toast(err.message)}});
$('deleteChatBtn').addEventListener('click',async()=>{if(!state.conversationId)return;if(!confirm('Delete all messages and shared files from this chat for both devices? The device will remain paired.'))return;try{await api('/v1/conversations/'+state.conversationId+'/clear',{method:'POST',body:{}});$('deviceDialog').close();await refreshChat();toast('Chat history deleted for both devices')}catch(e){toast(e.message)}});
$('removeDeviceBtn').addEventListener('click',async()=>{if(!state.conversationId)return;if(!confirm('Remove this paired device? This permanently deletes this chat and all its messages for both devices.'))return;try{await api('/v1/conversations/'+state.conversationId+'/device',{method:'DELETE'});$('deviceDialog').close();state.conversationId=null;localStorage.removeItem('nexa_conversation_id');state.seen.clear();await refreshAll();toast('Paired device removed')}catch(e){toast(e.message)}});
$('editMessageBtn').addEventListener('click',async()=>{const m=state.selectedMessage;if(!m)return;$('messageDialog').close();const value=prompt('Edit your message',m.body);if(value===null||!value.trim())return;try{await api('/v1/conversations/'+state.conversationId+'/messages/'+m.id,{method:'PATCH',body:{body:value.trim()}});await refreshChat()}catch(e){toast(e.message)}});
$('deleteMessageBtn').addEventListener('click',async()=>{const m=state.selectedMessage;if(!m)return;if(!confirm('Delete this message for everyone?'))return;try{await api('/v1/conversations/'+state.conversationId+'/messages/'+m.id,{method:'DELETE'});$('messageDialog').close();await refreshChat()}catch(e){toast(e.message)}});
$('addDeviceBtn').addEventListener('click',()=>{state.createdCode=null;switchView('pair');feedback('Create a new code to pair another device.')});
$('logoutBtn').addEventListener('click',()=>{if(!confirm('Sign out from this browser? This device will lose access to its current chats.'))return;localStorage.removeItem('nexa_device_id');localStorage.removeItem('nexa_token');localStorage.removeItem('nexa_conversation_id');state.deviceId=state.token=state.conversationId=null;state.conversations=[];state.seen.clear();if(state.poll)clearInterval(state.poll);switchView('pair');toast('Signed out')});
$('createCodeBtn').addEventListener('click',createCode);$('claimBtn').addEventListener('click',claimCode);
$('pairCode').addEventListener('input',e=>e.target.value=e.target.value.replace(/\D/g,'').slice(0,6));
$('composer').addEventListener('submit',e=>{e.preventDefault();sendMessage($('messageInput').value)});
$('messageInput').addEventListener('keydown',e=>{if(e.key==='Enter'&&!e.shiftKey){e.preventDefault();$('composer').requestSubmit()}});
$('messageInput').addEventListener('input',e=>{e.target.style.height='auto';e.target.style.height=Math.min(e.target.scrollHeight,110)+'px'});
$('fileInput').addEventListener('change',async e=>{const file=e.target.files[0];if(!file)return;show('filePreview',true);$('filePreview').textContent='Preparing '+file.name;try{await uploadFile(file)}catch(err){toast(err.message)}finally{show('filePreview',false);e.target.value=''}});
$('installBtn').addEventListener('click',async()=>{if(state.installPrompt){state.installPrompt.prompt();state.installPrompt=null;show('installBtn',false)}else toast('On iPad: Share → Add to Home Screen')});
window.addEventListener('beforeinstallprompt',e=>{e.preventDefault();state.installPrompt=e;show('installBtn',true)});
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshAll();startPolling()});
async function init(){
 try{await ensureDevice();if('Notification'in window&&Notification.permission==='default')await Notification.requestPermission()}catch{}
 if('serviceWorker'in navigator)navigator.serviceWorker.register('./sw.js').catch(()=>{});
 await refreshAll();if(state.conversations.length)switchView('chat');else switchView('pair');startPolling();
}
init();
})();