const CACHE='nexa-web-v3';const FILES=['./','./index.html','./styles.css','./app.js','./manifest.json','./icon.svg'];self.addEventListener('install',e=>e.waitUntil(caches.open(CACHE).then(c=>c.addAll(FILES))));self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k!==CACHE).map(k=>caches.delete(k))))));self.addEventListener('fetch',e=>{const u=new URL(e.request.url);if(u.origin!==location.origin)return;e.respondWith(fetch(e.request).then(r=>{if(r.ok){const copy=r.clone();caches.open(CACHE).then(c=>c.put(e.request,copy));}return r;}).catch(()=>caches.match(e.request).then(r=>r||caches.match('./index.html'))));});
self.addEventListener('push',event=>{
 let data={title:'New message on Nexa',body:'You have a new message',url:'./'};
 try{if(event.data)data={...data,...event.data.json()}}catch{}
 event.waitUntil(self.registration.showNotification(data.title||'Nexa',{
  body:data.body||'You have a new message',
  icon:'./icon.svg',
  badge:'./icon.svg',
  data:{url:data.url||'./'},
  tag:'nexa-message'
 }));
});
self.addEventListener('notificationclick',event=>{
 event.notification.close();
 event.waitUntil(clients.matchAll({type:'window',includeUncontrolled:true}).then(windows=>{
  const target=windows.find(w=>new URL(w.url).origin===location.origin);
  if(target)return target.focus();
  return clients.openWindow(event.notification.data?.url||'./');
 }));
});
