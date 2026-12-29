'use strict';
const el=id=>document.getElementById(id);
const esc=x=>String(x??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const apps=['SALSA','LIVEJOY','OLIVE','SUPERLIVE'];
let data,week='',team='',app='',tab='Semana',filter='',search='';
const options=(values,current)=>values.map(v=>`<option ${current===v?'selected':''}>${esc(v)}</option>`).join('');
const select=(name,values,current,label)=>`<label>${label}<select name="${name}" id="${name}">${options(values,current)}</select></label>`;
const input=(name,label,type='text',extra='required')=>`<label>${label}<input name="${name}" type="${type}" ${extra}></label>`;
const submit=label=>`<button class="primary">${label}</button>`;
const table=(heads,rows)=>`<div class="scroll"><table><thead><tr>${heads.map(h=>'<th>'+h+'</th>').join('')}</tr></thead><tbody>${rows.map(row=>'<tr>'+row.map(c=>'<td>'+c+'</td>').join('')+'</tr>').join('')}</tbody></table></div>${rows.length?'':'<p class="muted">Sin registros para esta selección.</p>'}`;
const shift=(date,n)=>new Date(Date.parse(date)+86400000*n).toISOString().slice(0,10);
const key=r=>r.APP+':'+r.SID;
const num=x=>x==null?'Sin datos':x.toLocaleString('es-CO',{maximumFractionDigits:4});
const diff=x=>x==null?'Sin datos':(x>0?'+':'')+num(x);
const distinct=rows=>new Set(rows.map(r=>r.PERSON)).size;
const paid=rows=>rows.filter(r=>r.PAID);
const sum=(rows,col)=>rows.reduce((n,r)=>n+(r[col]||0),0);
const unit=r=>r.APP==='SALSA'?'monedas':'USD';
const value=r=>r.APP==='SALSA'?r.PRODUCTION:r.USD;
const title=r=>r.NOMBRE?.trim()||'Nombre pendiente';
const label=r=>esc(title(r))+'<small>ID '+esc(r.SID)+'</small>';
const action=(r,text)=>`<button class="link" data-id="${r.index}">${text}</button>`;
const download='<div class="row"><button id="download">CSV</button><button class="primary" id="xlsx">Descargar Excel</button></div>';
async function api(path,body){
 const options=body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}
  :{signal:typeof AbortSignal.timeout==='function'?AbortSignal.timeout(60000):undefined};
 const res=await fetch('/panel/api/'+path,{cache:'no-store',...options});
 if(res.status===401){
  if(path==='login')throw Error('Revisa el usuario y la contraseña.');
  el('detail').close();login();return null
 }
 const text=await res.text(),json=text?JSON.parse(text):{};
 if(!res.ok)throw Error(json.error||'No se pudo guardar. Revisa la información.');
 return json;
}
function login(){location.replace('/login')}
function message(s){el('message').textContent=s;window.scrollTo(0,0)}
function progress(text){
 const root=el('root'),status=el('progress');
 root.setAttribute('aria-busy','true');
 const timer=setTimeout(()=>{status.textContent=text;status.hidden=false},450);
 return ()=>{
  clearTimeout(timer);status.hidden=true;status.textContent='';
  root.setAttribute('aria-busy','false');
 };
}
function busyButton(button,text){
 const label=button.innerHTML;
 button.disabled=true;
 button.setAttribute('aria-busy','true');
 button.textContent=text;
 return ()=>{button.innerHTML=label;button.disabled=false;button.removeAttribute('aria-busy')};
}
async function startPanel(){
 const done=progress('Preparando el panel…');
 try{await refresh()}
 catch{
  el('root').innerHTML='<article class="login" role="alert"><h2>No pudimos abrir el panel</h2><p>Comprueba tu conexión y vuelve a intentarlo.</p><button class="primary" id="retry">Reintentar</button></article>';
  el('retry').onclick=()=>location.reload();
 }finally{done()}
}
async function refresh(){
 data=await api('info');if(!data)return;
 if(!data.weeks.includes(week))week=data.weeks[0]||'';
 el('profile').textContent=data.admin?'Gestión de equipos':'Mi equipo';
 document.title='Imperium · '+el('profile').textContent;
 el('session').innerHTML=esc(data.team||'Administración')+(data.admin?' <a class="button compare" href="/"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M3 7h17l-5-5M21 17H4l5 5"/></svg>Comparar archivos</a>':' <button id="account">Mi cuenta</button> ')+ '<button id="exit" class="logout">Salir</button>';
 el('exit').onclick=()=>location.replace('/historico/logout');
 if(!data.admin)el('account').onclick=()=>{
  const dialog=el('detail');
  dialog.innerHTML=`<button type="button" onclick="this.closest('dialog').close()">Cerrar</button>
   <h2>Mi cuenta · ${esc(data.team)}</h2><p>Al guardar, vuelve a entrar con tu nueva contraseña.</p>
   <form data-op="password">
   ${input('current','Contraseña actual','password','required autocomplete="current-password"')}
   ${input('next','Nueva contraseña · mínimo 12 caracteres','password','required minlength="12" maxlength="128" autocomplete="new-password"')}
   ${input('repeat','Repetir nueva contraseña','password','required autocomplete="new-password"')}
   ${submit('Actualizar contraseña')}</form>`;
  dialog.showModal();
 };
 render();
 return true;
}
function render(){
 data.rows=[];data.freeSlots=[];exportRequest=null;
 const weeks=data.weeks;
 const tabs=['Semana','Constancia','Sorteo','Observaciones',...(data.admin?['Asignaciones','Tutoras','Superlive']:[])];
 const adminView=['Tutoras','Superlive','Sorteo'].includes(tab);
 el('root').innerHTML=`<div class="row"><h1>${esc(data.admin?'Panel de gestión':'Mi equipo · '+data.team)}</h1>${data.admin?'<a class="button primary" href="/?publicar">Cargar nómina</a>':''}</div>
 <nav aria-label="Secciones del panel">${tabs.map((t,i)=>`<button data-tab="${t}" aria-pressed="${t===tab}" class="${t===tab?'active':''}"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="${[
 'M3 20h18M6 16v-5m6 5V4m6 12V8',
 'M4 5h16v16H4zM4 10h16M8 3v4m8-4v4M9 15l2 2 4-4',
 'M8 4h8v5a4 4 0 0 1-8 0zM8 6H4v1q0 5 5 5m7-6h4v1q0 5-5 5m-3 1v5m-4 2h8',
 'M3 4h18v13H9l-6 4zM7 9h10M7 13h6',
 'M4 5h6v6H4zM14 14h6v6h-6zM7 11v6h7M10 8h7v6',
 'M16 21v-2a6 6 0 0 0-12 0v2M14 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0M17 4q6 3 0 7m1 3q4 2 3 7',
 'M2 12h5l3-8 4 16 3-8h5'
 ][i]}"/></svg>${t==='Asignaciones'?'Control de nómina':t}</button>`).join('')}</nav>
 ${adminView?'':`<div class="filters">${['Constancia','Observaciones'].includes(tab)?'':select('week',weeks,week,'Lunes de cierre')}
 ${data.admin && tab!=='Asignaciones'?select('team',['Todas',...data.teams.map(t=>t.TEAM)],team,'Tutora'):''}
 ${select('app',['Todas',...apps],app,'Aplicación')}${info('Filtros')}</div>`}<div id="view"></div>`;
 document.querySelectorAll('[data-tab]').forEach(b=>b.onclick=async()=>{
  tab=b.dataset.tab;el('message').textContent='';
  if(!weeks.includes(week))week=weeks[0]||'';
  filter=search='';render()
 });
 if(!adminView){
 if(el('week'))for(const o of el('week').options){const d=o.value;o.value=d;o.textContent=dateLabel(d)}
 if(el('week'))el('week').onchange=async e=>{
  const selected=e.target.value;
  week=selected;filter=search='';render()
 };
 el('app').onchange=e=>{app=e.target.selectedIndex?e.target.value:'';filter=search='';render()};
 if(el('team'))el('team').onchange=e=>{team=e.target.selectedIndex?e.target.value:'';filter=search='';render()};
 }
 if(tab==='Tutoras')return teams();
 if(tab==='Superlive')return cuts();
 if(tab==='Asignaciones'&&data.admin)publicationManager();
 if(!week){el('view').innerHTML='<article><h2>Aún no hay cortes publicados</h2>'+(data.admin?'Crea una tutora en Tutoras. Luego abre Cargar nómina y selecciona el equipo, la aplicación y el lunes de cierre.':'Tu administradora debe publicar la primera nómina.')+'</article>';return}
 if(tab==='Asignaciones')assign();
 if(tab==='Semana')weekly();
 if(tab==='Constancia'||tab==='Sorteo')steady(tab==='Sorteo');
 if(tab==='Observaciones')notes();
 if(el('download')){el('download').onclick=csv;el('xlsx').onclick=excel;}
}
const dateLabel=d=>d?new Date(d+'T12:00:00').toLocaleDateString('es-CO',{day:'numeric',month:'short',year:'numeric'}):'Sin fecha';
const money=v=>v==null?'Pendiente':v.toLocaleString('es-CO',{minimumFractionDigits:2,maximumFractionDigits:2})+' USD';
const display=r=>action(r,label(r));
function commission(r,app){
 if(app==='SUPERLIVE')return 'Comisión por definir';
 if(!r||r.PRODUCTION==null)return 'Sin reporte';
 if(r.COMISION!=null)return money(r.COMISION);
 if(!r.TEAM)return r.N>1?'Revisar asignación':'Falta asignar tutora';
 return 'Pendiente de cálculo';
}
function payment(r){
 if(!r||r.PRODUCTION==null)return 'Sin reporte';
 if(r.APP==='OLIVE'&&r.PRODUCTION!=null&&r.USD==null)return esc(r.PAY_SOURCE);
 if(r.APP==='SUPERLIVE'&&r.USD==null)return 'Por confirmar';
 if(!r.PAID)return 'Sin cobro';
 return r.USD==null?'Importe pendiente':money(r.USD)+(r.SALSA_CALCULATED?'':'<small>'+esc(r.PAY_SOURCE)+'</small>');
}
const badge=s=>`<span class="pill ${['Mejoró','Volvió a cobrar','Primer cobro observado','Cobró'].includes(s)?'up':['Dejó de cobrar','Disminuyó'].includes(s)?'down':''}">${esc(s)}</span>`;
function adminHeading(title,help,caption,button,path){
 return `<div class="opsHero"><svg viewBox="0 0 48 48" width="56" height="56" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" stroke-linecap="round" aria-hidden="true"><path d="${path}"/></svg><div><h2>${title} ${info(help)}</h2><p>${caption}</p></div><button id="newEntry" type="button" aria-controls="opsEditor" aria-expanded="false">＋ ${button}</button></div>`;
}
function editPanel(open){
 const panel=el('opsEditor'),button=el('newEntry');
 panel.hidden=!open;
 button.setAttribute('aria-expanded',String(open));
 if(!open){panel.replaceChildren();button.focus();return}
 panel.querySelector('input:not([type=hidden]):not([readonly]),select')?.focus();
 panel.querySelector('[data-cancel]').onclick=()=>editPanel(false);
}
function teams(){
 const active=data.teams.filter(t=>t.ACTIVE).length;
 el('view').innerHTML=`<article class="opsDesk">
 ${adminHeading('Tutoras','Acceso de tutoras','Gestiona el acceso de cada tutora a su equipo.','Nueva tutora','M26 16a7 7 0 1 1-14 0 7 7 0 1 1 14 0ZM5 39v-3a14 11 0 0 1 28 0v3ZM31 10a7 7 0 0 1 0 13m4 4q8 2 8 12')}
 <div id="opsEditor" hidden></div>
 <div class="opsTools"><div role="group" aria-label="Estado de las tutoras" class="opsFilters">${[['Todas',data.teams.length],['Activas',active],['Inactivas',data.teams.length-active]].map(([label,n],i)=>`<button data-status="${i}" aria-pressed="${i===0}">${label} <b>${n}</b></button>`).join('')}</div>
 <input type="search" id="teamSearch" placeholder="Buscar tutora" aria-label="Buscar tutora"></div>
 <div id="teamDirectory"></div></article>`;
 function edit(t){
  el('opsEditor').innerHTML=`<h3>${t?'Cambiar contraseña de '+esc(t.TEAM):'Crear acceso'}</h3>
   <form data-op="team"><input type="hidden" name="mode" value="${t?'reset':'add'}">
   <label>Usuario<input name="team" autocomplete="off" required maxlength="60" ${t?'readonly value="'+esc(t.TEAM)+'"':''}></label>
   <label>Contraseña nueva · mínimo 12 caracteres<input type="password" name="pass" minlength="12" required autocomplete="new-password"></label>
   <div class="opsEnd"><button type="button" data-cancel>Cancelar</button>${submit(t?'Guardar contraseña':'Crear cuenta')}</div></form>`;
  editPanel(true);
 }
 el('newEntry').onclick=()=>edit();
 const fold=x=>x.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g,'');
 let status='0';
 function draw(){
  const q=fold(el('teamSearch').value.trim());
  const list=data.teams.filter(t=>(status==='0'||t.ACTIVE===(status==='1'))&&fold(t.TEAM).includes(q));
  el('teamDirectory').innerHTML=list.map((t,i)=>`<div class="opsAccount">
   <div class="opsPerson"><span aria-hidden="true">${monogram(t.TEAM)}</span><b>${esc(t.TEAM)}</b></div>
   <span class="opsState ${t.ACTIVE?'enabled':''}">${t.ACTIVE?'Activa':'Inactiva'}</span>
   <button type="button" data-reset="${i}" aria-label="Cambiar contraseña de ${esc(t.TEAM)}">Cambiar contraseña</button>
   <form data-op="active"><input type="hidden" name="team" value="${esc(t.TEAM)}"><button aria-label="${t.ACTIVE?'Desactivar':'Activar'} a ${esc(t.TEAM)}">${t.ACTIVE?'Desactivar':'Activar'}</button></form></div>`).join('')||
   `<p class="noteEmpty">${data.teams.length?'No hay tutoras para esta búsqueda.':'Crea la primera cuenta con «Nueva tutora».'}</p>`;
  el('teamDirectory').querySelectorAll('[data-reset]').forEach(b=>b.onclick=()=>edit(list[b.dataset.reset]));
 }
 const filters=document.querySelectorAll('.opsDesk [data-status]');
 filters.forEach(b=>b.onclick=()=>{status=b.dataset.status;filters.forEach(x=>x.setAttribute('aria-pressed',String(x===b)));draw()});
 el('teamSearch').oninput=draw;
 draw();
}
function cuts(){
 const active=data.teams.filter(t=>t.ACTIVE);
 const opts=items=>items.map(t=>`<option value="${esc(t.TEAM)}">${esc(t.TEAM)}</option>`).join('');
 el('view').innerHTML=`<article class="opsDesk">
 ${adminHeading('Superlive','Corte de Superlive','Cortes semanales de diamantes y pagos confirmados.','Nuevo corte','M5 17 14 7h20l9 10-19 25L5 17Zm0 0h38M14 7l10 35L34 7M17 17l7-10 7 10')}
 <div id="opsEditor" hidden></div>
 ${active.length?'':'<p class="opsTip">Activa una tutora en Tutoras para registrar un corte.</p>'}
 <div class="opsTools"><h3>Historial de cortes</h3><select id="cutTeam" aria-label="Filtrar por tutora"><option value="">Todas las tutoras</option>${opts(data.teams)}</select>
 <input type="search" id="cutQuery" placeholder="Nombre o ID" aria-label="Buscar por nombre o ID"></div>
 <button id="cutLayout" type="button" aria-pressed="false">Ver tabla y ordenar</button><div id="cutRows"></div>
 <details class="opsExplain"><summary>Cómo se calcula el estimado</summary><p>Se resta el acumulado del lunes anterior y se divide la diferencia por la tasa del corte. Sin corte anterior no hay estimación. El pago confirmado se registra por separado.</p></details></article>`;
 el('newEntry').disabled=!active.length;
 el('newEntry').onclick=()=>{
  el('opsEditor').innerHTML=`<h3>Registrar corte</h3>
   <form data-op="cut"><fieldset><legend>Cuenta y período</legend>
   <label>Tutora<select name="team" required><option value="">Selecciona una tutora</option>${opts(active)}</select></label>
   ${input('w','Lunes de cierre','date','required min="2020-01-06" step="7"')}
   ${input('sid','ID de Superlive','text','required maxlength="60" inputmode="numeric" pattern="[0-9]+"')}
   ${input('nombre','Nombre de la streamer')}${input('alta','Ingreso · opcional','date','')}</fieldset>
   <fieldset><legend>Diamantes y pago</legend>
   ${input('total','Diamantes acumulados','number','required min="0" placeholder="Total del perfil"')}
   ${input('rate','Diamantes por USD','number','required min="1" value="150"')}
   ${input('paid','Pago confirmado en USD','number','min="0" step="0.01" placeholder="Pendiente"')}
   <p>Deja el pago vacío si está pendiente. Escribe 0 si confirmaste que no cobró.</p></fieldset>
   <p class="opsTip">El primer corte sirve de base. Si el ID ya tiene un corte ese lunes, el nuevo registro lo sustituye.</p>
   <div class="opsEnd"><button type="button" data-cancel>Cancelar</button>${submit('Guardar corte')}</div></form>`;
  const selected=el('cutTeam').value;
  if(active.some(t=>t.TEAM===selected))el('opsEditor').querySelector('select').value=selected;
  editPanel(true);
 };
 el('cutLayout').onclick=()=>{
  const wide=el('cutRows').classList.toggle('wide');
  el('cutLayout').textContent=wide?'Ver por streamer':'Ver tabla y ordenar';
  el('cutLayout').setAttribute('aria-pressed',String(wide));
 };
 const pages=pager('cutRows','super',p=>{
  if(!p.items.length)return '<p class="noteEmpty">No hay cortes para esta selección.</p>';
  return table(['Cierre','Streamer','Tutora','Acumulado','Diferencia','Estimación USD','Pago confirmado'],p.items.map(r=>{
   const d=r.PRIOR==null?null:r.PRODUCTION-r.PRIOR;
   return [dateLabel(r.W),pageTitle(r),esc(r.TEAM),num(r.PRODUCTION),d==null?'Sin base':d<0?'Revisar reinicio':diff(d),d==null?'Falta corte anterior':d<0?'Revisar reinicio':money(d/r.RATE),`<span class="opsState ${r.USD==null?'':'enabled'}">${money(r.USD)}</span>`]
  }))
 },{team:'',app:'SUPERLIVE'});
 const reset=()=>pages.reset({team:el('cutTeam').value,q:el('cutQuery').value.trim()});
 el('cutTeam').onchange=reset;
 el('cutQuery').oninput=delaySearch(reset);
}
function note(n,r){
 return `<section class="note">${r?`<div class="row">${display(r)}<span>${r.APP} · Tutora ${esc(r.TEAM)}</span></div>`:''}<p>${esc(n.BODY)}</p><small>Escribió ${esc(n.AUTHOR)} · ${new Date(n.CREATED).toLocaleString('es-CO',{dateStyle:'medium',timeStyle:'short',timeZone:'America/Bogota'})}</small></section>`;
}
function monogram(name){
 return esc(name.trim().split(/\s+/).slice(0,2).map(part=>Array.from(part)[0]).join('').toUpperCase());
}
function openRow(r,close){
 const phone=(r.PHONE||'').replace(/\D/g,'');
 const dlg=el('detail');
 const sections=[['results','Resultados'],['follow','Observaciones'],['accounts','Cuentas']];
 dlg.innerHTML=`<div class="personDesk">
 <div class="personTop">
 <div class="personIdentity"><span aria-hidden="true" class="personSeal">${monogram(title(r))}</span>
 <div><h2 id="personName">${esc(title(r))}</h2><small>${esc(r.APP)} <span>·</span> ID ${esc(r.SID)}</small></div>
 <button type="button" id="close" aria-label="Cerrar ficha" title="Cerrar ficha">×</button></div>
 <div class="personSwitch" role="group" aria-label="Secciones de la ficha">${sections.map(([key,name])=>`<button type="button" aria-controls="profile-${key}" data-section="${key}">${name}</button>`).join('')}</div></div>
 <div class="personBody">
 <div class="personFacts"><div><small>Tutora</small><b>${esc(r.TEAM||'Por asignar')}</b></div><div><small>Ingreso</small><b>${dateLabel(r.JOINED)}</b></div><div><small>Cierre consultado</small><b>${dateLabel(close||r.W)}</b></div>
 ${phone?`<a href="https://wa.me/${phone}" target="_blank" rel="noopener" title="${esc(r.PHONE)}">WhatsApp ↗</a>`:''}</div>
 <section id="profile-accounts" hidden><div id="linkedApps"></div>${linkEditor(r)}<p id="accountHint" class="muted">Consulta aquí las otras cuentas vinculadas a esta streamer.</p></section>
 <section id="profile-results"><div id="accountChart" aria-live="polite"></div>
 <h3>Historial por cierre</h3><div id="accountHistory"></div>
 ${data.admin&&r.APP==='SALSA'&&r.PAID?`<details><summary>Registrar pago individual del ${dateLabel(r.W)}</summary><p>La comisión de la tutora se calcula sobre el bono de agencia. El pago automático equivale a las monedas divididas entre 650. Solo introduce un importe para sustituir el cálculo. Guarda el campo vacío para volver al cálculo automático.</p>
 <form data-op="payment" data-index="${r.index}">${input('paid','Pago de la streamer en USD','number','min="0.01" step="0.01" value="'+(r.SALSA_CALCULATED?'':r.USD??'')+'"')}${submit('Guardar importe')}</form></details>`:''}
 </section><section id="profile-follow" hidden>
 ${r.TEAM?`<form data-op="note"  data-index="${r.index}"><label>Nueva observación · ${esc(r.TEAM)}<textarea name="body" maxlength="2000" rows="4" placeholder="Escribe el seguimiento de esta streamer…" required></textarea></label>${submit('Registrar observación')}</form>
 <h3>Seguimiento · <span id="commentCount"></span></h3><div id="comments"></div>`:'<p class="alert">Asigna esta cuenta a una tutora para registrar observaciones.</p>'}
 </section></div></div>`;
 const switchTo=id=>{
  dlg.querySelectorAll('[data-section]').forEach(btn=>{
   const active=btn.dataset.section===id;
   btn.setAttribute('aria-pressed',String(active));
   el('profile-'+btn.dataset.section).hidden=!active;
  });
  dlg.scrollTop=0;
 };
 dlg.querySelectorAll('[data-section]').forEach(btn=>btn.onclick=()=>switchTo(btn.dataset.section));
 switchTo('results');
 profilePages(r,close);bindLinks(r);
 el('detail').setAttribute('aria-labelledby','personName');
 el('close').onclick=()=>el('detail').close();
 if(!el('detail').open)el('detail').showModal();el('detail').scrollTop=0;
}
document.addEventListener('click',async e=>{
 const b=e.target.closest('[data-id]');if(!b)return;
 const selected=data.rows[b.dataset.id];
 if(selected){
  openRow(selected);
  if(b.hasAttribute('data-write')){
   el('detail').querySelector('[data-section=follow]').click();
   el('detail').querySelector('textarea[name=body]')?.focus();
  }
 }
});
document.addEventListener('submit',async e=>{
 e.preventDefault();
 const form=e.target,btn=e.submitter||form.querySelector('button');let op=btn?.hasAttribute('data-different')?'different':form.dataset.op;
 const b=Object.fromEntries(new FormData(form));
 if(op==='rejoin'){
  if(btn.disabled||form.saving||form.selection?.length!==2)return;
  const [a,z]=form.selection;
  Object.assign(b,{app:a.APP,sid:a.SID,otherApp:z.APP,otherId:z.SID});
  form.saving=true;
 }
 if(op==='reviewLink'||op==='different'){
  if(btn.disabled||form.saving)return;
  const rows=form.selection||[];
  if(rows.length<2)return;
  const list=rows.map(x=>title(x)+' · '+x.APP+' · '+x.SID).join('\n');
  const question=op==='different'?'¿Cada cuenta seleccionada pertenece a una persona distinta? Se descartarán las coincidencias entre ellas para todos los cierres. Las demás seguirán pendientes.':
   '¿Las '+rows.length+' cuentas son de la misma persona? Contarán como una persona en todos los cierres y para la constancia. Se unirán sus vínculos anteriores y se conservarán los pagos por aplicación.';
  if(!confirm(question+'\n\n'+list))return;
  form.saving=true;
  Object.assign(b,{w:rows[0].W,count:String(rows.length)});
  rows.forEach((r,i)=>{b['app'+i]=r.APP;b['sid'+i]=r.SID});
 }
 if(op==='link'){
  const other=data.rows[el('pairAccount').value];
  if(!other)return;
  if(el('linkMode').value==='same')op='rejoin';
  else if(!confirm('¿Vincular estas cuentas en todos los cierres? Se contarán como una persona para la constancia. Los pagos y las comisiones se conservan.\n\n'+describe(data.rows[form.dataset.index])+'\n'+describe(other)))return;
  Object.assign(b,{otherApp:other.APP,otherId:other.SID});
 }
 if(op==='unlink'&&!confirm('¿Separar esta cuenta en todos los cierres? Se recalculará la constancia por separado. Los importes se conservan.'))return;
 if(op==="joinDate"&&form.account){const r=form.account;Object.assign(b,{sid:r.SID,app:r.APP,w:r.W,team:r.TEAM})}
 if(form.dataset.index){
 const r=data.rows[form.dataset.index];Object.assign(b,{sid:r.SID,app:r.APP,w:r.W,team:b.team||r.TEAM});
 }
 if(op==='active'&&!confirm('¿'+btn.textContent.trim()+' el acceso de '+b.team+'? Sus registros se conservarán.'))return;
 if(op==='cut'&&!confirm('¿Guardar el corte del '+dateLabel(b.w)+' para '+b.nombre+' (ID '+b.sid+') con '+b.team+'?\n\n'+num(Number(b.total))+' diamantes acumulados · Pago '+(b.paid===''?'pendiente':money(Number(b.paid)))+'. Si ya existe un corte para ese ID y lunes, se sustituirá.'))return;
 if(op==='resolve'&&!confirm('¿Asignar '+title(data.rows[form.dataset.index])+' (ID '+b.sid+') a '+b.team+' en '+b.app+' para el cierre del '+dateLabel(b.w)+'?\n\nSolo esta tutora recibirá la comisión en el panel y en la nómina del histórico vinculada al cierre. Los archivos ya descargados deben generarse de nuevo.'))return;
 const restore=busyButton(btn,'Guardando…');
 try{
 if(op==='password' && b.next!==b.repeat)throw Error('Las contraseñas no coinciden.');
 delete b.repeat;
 if(!await api('guardar',{...b,op}))return;
 if(op==='password'){location.replace('/login?updated');return}
 reopenReview=form.caseOrigin;form.closest('#reviewDialog')?.close();
 el('detail').close();message(op==='rejoin'?'Reintegro registrado. Se conserva el historial de cada ID.':op==='different'?'Coincidencia descartada. Las cuentas siguen separadas.':op==='reviewLink'?'Cuentas vinculadas. Se conserva el historial de cada aplicación.':op==='joinDate'?'Fecha guardada para este cierre. Actualiza también el Excel.':'Cambios guardados.');
 if(op==='cut')week=b.w;
 const done=progress('Actualizando el panel…');
 el('root').inert=true;
 try{await refresh()}
 catch{message('La operación se completó. Recarga la página para actualizar los datos.')}
 finally{done();el('root').inert=false}
 }catch(error){const text=error instanceof TypeError?'No pudimos confirmar la operación. Comprueba tu conexión y revisa los datos antes de repetirla.':error.message;if(form.closest('#reviewDialog')||op==='rejoin'){const errorBox=form.querySelector('[role=alert]');errorBox.hidden=false;errorBox.textContent=text}else if(el('detail').open)alert(text);else message(text)}
 finally{restore();if(form.saving){form.saving=false}}
});
async function excel(){
 const restore=busyButton(el('xlsx'),'Preparando Excel…');
 const name=['Imperium',tab,(tab==='Sorteo'?'':team)||data.team||'Agencia',tab==='Sorteo'?shift(week,-4).slice(0,7):week].join('-')+'.xlsx';
 try{
 const {sheets,provisional}=await exportRequest();
 const res=await fetch('/panel/api/excel',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(sheets)});
 if(!res.ok)throw Error();
 const a=document.createElement('a');
 a.href=URL.createObjectURL(await res.blob());a.download=(provisional?'PROVISIONAL-':'')+name;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1500);
 }catch{message('No se pudo descargar el informe. Verifica tu conexión y tu sesión.')}finally{restore()}
}
async function csv(){
 const restore=busyButton(el('download'),'Preparando CSV…');
 const name=tab+'-'+(tab==='Sorteo'?shift(week,-4).slice(0,7):week)+'.csv';
 try{
 const {csv:exportRows,provisional}=await exportRequest();
 const encode=x=>typeof x==='number'?String(x).replace('.',','):'"'+String(x??'').replace(/^[\s]*[=+@-]/,m=>"'"+m).replaceAll('"','""')+'"';
 const a=document.createElement('a');
 a.href=URL.createObjectURL(new Blob(['\uFEFF'+exportRows.map(row=>row.map(encode).join(';')).join('\r\n')],{type:'text/csv;charset=utf-8'}));
 a.download=(provisional?'PROVISIONAL-':'')+name;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000);
 }catch{message('No se pudo descargar la selección.')}finally{restore()}
}
startPanel();


function publicationManager(){
 const card=document.createElement('article');
 card.className='publicationDesk';
 el('view').before(card);
 card.innerHTML=`<details><summary>Gestión de publicaciones</summary>
 <p class="muted">Consulta todos los cierres. Revertir recupera la versión anterior si existe. Los períodos retirados se pueden restaurar desde la papelera.</p>
 <div class="filters"><label>Mostrar<select><option value="current">Publicaciones vigentes</option><option value="versions">Versiones anteriores</option><option value="trash">Papelera</option></select></label>
 <label>Buscar en todos los cierres<input type="search" placeholder="Tutora, aplicación o período"></label></div>
 <div class="pubRows" aria-live="polite"></div></details>`;
 const box=card.querySelector('.pubRows'),mode=card.querySelector('select'),q=card.querySelector('input'),menu=card.querySelector('details');
 let serial=0;
 async function show(offset=0,navigate=false){
  const token=++serial,active=mode.value==='current';
  box.textContent='Consultando publicaciones…';
  try{
   const all=await api('publicaciones?'+new URLSearchParams({mode:mode.value,q:q.value.trim(),offset}));
   if(!all||token!==serial||!card.isConnected)return;
   const rows=all.slice(0,10);
   box.innerHTML=rows.map((r,i)=>`<div class="pubRow"><div><b>${esc(r.LABEL)}</b>
    <small>${esc(r.ACTOR)} · ${esc(r.ACTION_NAME)} · ${esc(r.CREATED.slice(0,19))}${r.ENDED?' · Retirada el '+esc(r.ENDED.slice(0,19)):''}</small>
    <small>${!r.IN_PANEL?'Solo histórico':active?(r.HAS_PREVIOUS?'Recupera la versión anterior':'Se retirará este cierre del equipo'):'Panel e histórico'}</small></div>
    <button data-pub="${i}">${active?'Revertir':'Restaurar'}</button></div>`).join('')||'<p>Sin publicaciones para esta búsqueda.</p>';
   if(!rows.length&&offset)return show(0,true);
   const total=Number(rows[0]?.TOTAL_ROWS||0),current=offset/10+1,last=Math.ceil(total/10);
   if(last>1){
    const start=Math.max(1,Math.min(current-1,last-2));
    const visible=Array.from({length:Math.min(3,last)},(_,i)=>start+i);
    const jump=(i,label,aria,edge=false)=>`<button type="button" data-jump="${i}" title="${aria}" aria-label="${aria}" ${!edge&&i===current?'aria-current="page"':''} ${i<1||i>last||edge&&i===current?'disabled':''}>${label}</button>`;
    box.insertAdjacentHTML('beforeend',`<div class="pubPager"><span>${offset+1}–${offset+rows.length} de ${num(total)} · Página ${current} de ${last}</span><div role="group" aria-label="Páginas de publicaciones">
     ${jump(1,'«','Primera página',true)}${jump(current-1,'‹','Página anterior')}${visible.map(i=>jump(i,i,'Página '+i)).join('')}${jump(current+1,'›','Página siguiente')}${jump(last,'»','Última página',true)}</div></div>`);
    box.querySelectorAll('[data-jump]').forEach(btn=>btn.onclick=()=>show((Number(btn.dataset.jump)-1)*10,true));
   }
   if(navigate){box.tabIndex=-1;box.focus({preventScroll:true});box.scrollIntoView({block:'start'})}
   box.querySelectorAll('[data-pub]').forEach(btn=>btn.onclick=async()=>{
    const r=rows[btn.dataset.pub];
    const effect=active?(r.HAS_PREVIOUS?'Se recuperará la versión anterior en el histórico y el panel.':'Se retirará esta publicación del histórico y del panel. Podrás recuperarla en la papelera.'):
     r.IN_PANEL?'Se restaurará esta versión en el panel y el histórico. Si existe otra vigente, se conservará en versiones anteriores.':'Se restaurará únicamente en el histórico.';
    if(!confirm((active?'¿Revertir ':'¿Restaurar ')+r.LABEL+'?\n\n'+effect))return;
    const done=busyButton(btn,'Guardando…');
    try{
     if(!await api('guardar',{op:active?'undoPublication':'restorePublication',rev:r.REV}))return;
     message(active?'Publicación revertida.':'Versión restaurada.');
     await refresh();
     const next=document.querySelector('.publicationDesk details');
     if(next)next.open=true;
    }catch(e){message(e.message)}finally{done()}
   });
  }catch(e){if(token===serial)box.textContent=e.message}
 }
 menu.ontoggle=()=>{if(menu.open)show()};
 mode.onchange=()=>{show()};
 q.oninput=delaySearch(()=>{show()});
}
