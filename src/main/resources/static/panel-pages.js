'use strict';
let exportRequest;
function remember(r){
 if(r.index==null){
  r.index=data.freeSlots.pop()??data.rows.length;
  data.rows[r.index]=r;
 }
 return r;
}
function releaseRows(node){
 for(const child of node.querySelectorAll('[data-id],[data-index]')){
  const index=Number(child.dataset.id??child.dataset.index);
  if(data.rows[index]){data.rows[index]=null;data.freeSlots.push(index)}
 }
}
const pageTitle=r=>display(remember(r));
const delaySearch=(fn)=>{let timer;return e=>{clearTimeout(timer);const q=e.target.value.trim();timer=setTimeout(()=>{if(e.target.isConnected)fn(q)},300)}};
function footer(p){
 if(!p.total)return '';
 const start=(p.page-1)*p.size;
 const sizes=[10,15,25,50,100];
 const buttons=[...new Set([1,p.page-1,p.page,p.page+1,p.pages])].filter(i=>i>=1&&i<=p.pages).sort((a,b)=>a-b);
 return `<div class="pager">
 <span role="status">${start+1}–${Math.min(start+p.size,p.total)} de ${num(p.total)} registros</span>
 <label>Por página<select data-size>${sizes.map(i=>`<option ${i===p.size?'selected':''}>${i}</option>`).join('')}</select></label>
 <div role="group" aria-label="Páginas">
 <button type="button" data-page="${p.page-1}" ${p.page===1?'disabled':''} aria-label="Anterior">‹</button>
 ${buttons.map((i,j)=>(j&&i>buttons[j-1]+1?'<span>…</span>':'')+`<button type="button" data-page="${i}" aria-label="Página ${i}" ${i===p.page?'aria-current="page"':''}>${i}</button>`).join('')}
 <button type="button" data-page="${p.page+1}" ${p.page===p.pages?'disabled':''} aria-label="Siguiente">›</button></div></div>`;
}
function pager(id,view,draw,params={},size=25){
 const node=el(id);
 let serial=0;
 const args={view,page:1,size,sort:-1,dir:'asc',week,team,app,...params};
 const request=(extra={})=>api('pagina?'+new URLSearchParams({...args,...extra}));
 async function load(extra={}){
  if(!node.isConnected)return;
  const token=++serial;
  Object.assign(args,extra);
  node.setAttribute('aria-busy','true');
  if(!node.children.length)node.innerHTML='<div class="table-wait" role="status" aria-label="Consultando registros"></div>';
  try{
   const p=await request();
   if(!p||serial!==token||!node.isConnected)return;
   args.page=p.page;
   const left=node.querySelector('.scroll')?.scrollLeft||0;
   releaseRows(node);
   node.innerHTML=draw(p)+footer(p);
   if(view==='week'||view==='super'){
    const headers=[...node.querySelectorAll('thead th')].map(th=>th.textContent);
    node.querySelectorAll('tbody tr').forEach(row=>[...row.cells].forEach((cell,i)=>cell.dataset.label=headers[i]));
   }
   const scroll=node.querySelector('.scroll');
   if(scroll){
    scroll.scrollLeft=left;
    scroll.setAttribute('tabindex','0');
    scroll.querySelectorAll('thead th').forEach((th,i)=>{
     if(th.textContent==='Resolver'||view==='super'&&i>3)return;
     const order=i===args.sort?args.dir:'';
     th.setAttribute('aria-sort',order==='asc'?'ascending':order?'descending':'none');
     const btn=document.createElement('button');btn.type='button';btn.className='sort-button';
     btn.textContent=th.textContent;th.replaceChildren(btn);
     if(view==='week' && tips[btn.textContent])btn.insertAdjacentHTML('afterend',info(btn.textContent));
     btn.onclick=()=>load({sort:i,dir:order==='asc'?'desc':'asc',page:1});
    });
   }
   node.querySelectorAll('[data-page]').forEach(b=>b.onclick=async()=>{
    await load({page:Number(b.dataset.page)});
    if(node.getBoundingClientRect().top<0)node.scrollIntoView({block:'start'});
   });
   const select=node.querySelector('[data-size]');
   if(select)select.onchange=()=>load({size:Number(select.value),page:1});
  }catch(error){
   if(token!==serial||!node.isConnected)return;
   console.error(error);
   if(view==='issues'&&el('loadSummary')?.querySelector('.table-wait,.alert')){
    const summary=el('loadSummary');
    summary.innerHTML='<p class="alert">No se pudo consultar el cierre. <button type="button">Reintentar</button></p>';
    summary.querySelector('button').onclick=()=>load();
   }
   node.innerHTML='<p class="alert">No se pudieron consultar los registros. <button type="button">Reintentar</button></p>';
   node.querySelector('button').onclick=()=>load();
  }finally{if(token===serial)node.removeAttribute('aria-busy')}
 }
 load();
 return {reset:params=>load({...params,page:1}),all:params=>request({...params,export:true}),node};
}
const weeklyHeads=['Streamer','ID','Tutora','Aplicación','Ingreso','Anterior','Actual','Cambio','Unidad','Estado','Cobró','Pago streamer USD','Comisión tutora USD','WhatsApp','Cambio (%)','Monedas con cobro','Monedas sin cobro','Origen del pago','Actividad general','Dos semanas sin cobrar','Pago anterior Salsa USD','Cambio de pago Salsa USD'];
function exportLine({r,a,b,state,delta,percent,reason,activity,twoWeeks,previousPay,currentPay,payDelta}){
 const coins=b?.APP==='SALSA'?b.PRODUCTION:null;
 return [title(r),r.SID,r.TEAM||'Por asignar',r.APP,r.JOINED,a&&value(a),b&&value(b),delta??reason,unit(r),state,b?.PAID?'Sí':['Pago por confirmar','Falta el corte','Revisar cierre'].includes(state)?'Pendiente':'No',currentPay??b?.USD??(b?.PAID?'Pendiente':null),b?.COMISION??commission(b,r.APP),r.PHONE,percent,coins==null?null:b.PAID?coins:0,coins==null?null:b.PAID?0:coins,b?.SALSA_CALCULATED?'Calculado':b?.PAY_SOURCE??'Sin reporte',activity,twoWeeks?'Sí':'',previousPay,payDelta];
}
const summaryHeads=['Aplicación','Antes','Ahora','Variación','Ingresos en la app','Ingresos con cobro','Con cobro','Diferencia con cobro','Unidad','Comisión tutora USD'];
function weeklyWarnings(p){
 const warnings=[];
 if(!p.ready)warnings.push('Comparación incompleta',...p.missing,...p.prior);
 if(p.salsaChecks)warnings.push('Posibles cobros duplicados en Salsa · '+p.salsaChecks+' teléfonos por revisar');
 if(p.unassigned)warnings.push(p.unassigned+' cobros sin asignar');
 if(p.idChecks)warnings.push(p.idChecks+' ID coincidentes entre aplicaciones');
 if(p.identityChecks)warnings.push(p.identityChecks+' teléfonos por verificar');
 if(p.noDate)warnings.push(p.noDate+' fechas por revisar');
 if(p.pendingAmounts)warnings.push(p.pendingAmounts+' importes por confirmar');
 return warnings;
}
function annotated(rows,warnings){
 const [headers,...items]=rows;
 const status=warnings.length?'Provisional':'Sin alertas de cobertura';
 const note=warnings.join(' / ');
 if(!items.length)items.push(['Sin resultados',...Array(headers.length-1).fill('')]);
 return [[...headers,'Estado del informe','Observaciones del cierre'],...items.map(row=>[...row,status,note])];
}
function weeklyFile(p){
 const selected=p.selection,details=p.details;
 const sheet=(name,list)=>({name,rows:[weeklyHeads,...list.map(exportLine)]});
 const selection=sheet('Selección',selected);
 const compared=new Set(p.summary.filter(s=>s[3]!=null).map(s=>s[0]));
 const alerts=weeklyWarnings(p);
 const csv=annotated(selection.rows,alerts);
 return {csv,provisional:alerts.length>0,sheets:[
 {name:'Resumen',rows:[['Imperium',team||data.team||'Todos los equipos',week,app||'Todas las aplicaciones'],['Estado del informe',alerts.length?'Provisional':'Sin alertas de cobertura'],...alerts.map(a=>[a]),
 ['Personas según vínculos actuales',p.counts.Cobraron],['Cuentas con cobro',p.accounts],
 ['Reportado o confirmado USD',p.reported],['Calculado Salsa USD',p.salsaCalculated],['Reportado por Olive USD',p.calculated],['Total pagos con importe USD',p.income],['Pendientes de importe o pago',p.pendingAmounts],['Comparación',p.ready?'Disponible':'Provisional'],...Object.entries(p.counts).map(([k,v])=>[k==='Nuevas'?'Nuevos ingresos':k,v]),summaryHeads,...p.summary,...(p.salsa?.reported?[['Salsa','Producción total','Monedas con cobro','Monedas sin cobro'],['Monedas',p.salsa.total,p.salsa.paid,p.salsa.unpaid]]:[])]},
 selection,sheet('Cobraron',details.filter(x=>x.b?.PAID)),sheet('Nuevos ingresos',details.filter(x=>x.fresh)),sheet('Ingresos por aplicación',details.filter(x=>x.appEntry)),
 sheet('Para seguimiento',details.filter(x=>x.twoWeeks||x.stoppedHere||x.state==='Dejó de cobrar'||x.delta<0||x.payDelta<0||x.b?.APP==='SALSA'&&!x.b.PAID&&x.b.PRODUCTION>0)),
 sheet('Continúan',details.filter(x=>x.a?.PAID&&x.b?.PAID)),
 sheet('Solo en la actual',details.filter(x=>x.b?.PAID&&!x.a?.PAID&&compared.has(x.r.APP))),
 {name:'Evolución',rows:[['Cierre','Chicas con cobro'],...p.trend]}]};
}
const tips={
 'Control de nómina':'Las cargas indican qué equipos publicaron. Revisa por separado las asignaciones, las identidades y los datos faltantes. Un teléfono compartido no confirma una identidad.',
 'Personas':'Cada identidad vinculada cuenta una vez. Dos cuentas no vinculadas cuentan por separado. Confirma los vínculos antes de usar este total como cifra definitiva.',
 'Observaciones del equipo':'Busca por nombre, ID o texto. Abre la ficha para registrar una nota. La tutora y la administración pueden ver las notas de su equipo.',
 'Pendientes y conflictos':'Las cuentas sin coincidencia quedan pendientes. Si dos equipos reclaman una cuenta, verifica la tutora antes de asignarla.',
 'Acceso de tutoras':'Crea una cuenta por equipo. Usa Cambiar contraseña junto al nombre de la tutora. Suspender el acceso conserva los registros.',
 'Corte de Superlive':'Registra los diamantes acumulados. El sistema resta el corte anterior. Si el contador se reinició, revisa el resultado antes de confirmar el pago.',
 'Filtros':'El lunes de cierre corresponde a la semana que terminó el domingo anterior. Elige una aplicación para consultar sus cifras por separado. Todas consolida las cuentas vinculadas.',
 'Chicas que cobraron':'Cada barra cuenta personas con cobro en ese cierre. Una persona vinculada cuenta una vez aunque cobre en varias aplicaciones. S/C indica que falta el corte.',
 'Cambio':'Actual menos anterior, haya cobro o no. Se comparan monedas en Salsa y USD en las demás aplicaciones. En Salsa, Pago streamer compara dólares. Por debajo de 19.500 monedas el pago es cero. Sin reporte no se calcula la diferencia. En LiveJoy, «Sin registro anterior» significa que la streamer no aparece en la nómina de la semana pasada. «Sin registro actual» indica que no aparece en la de la semana seleccionada. La ausencia no equivale a 0 USD. Si el valor anterior era cero, se muestra el cambio sin porcentaje.',
 'Estado':'La primera línea corresponde a la aplicación. Si cobró en cualquiera de sus cuentas vinculadas, figura activa en general. Dos semanas sin cobrar señala que debe revisar el caso. No se retira a nadie automáticamente.',
 'Anterior':'Resultado del cierre de hace siete días. Sin datos significa que falta el valor. Un cero sí es un registro.',
 'Actual':'Resultado del cierre elegido. En Salsa son las monedas registradas, con o sin cobro.',
 'Pago streamer':'Importe individual en dólares. En Salsa, desde 19.500 monedas, se divide el total de monedas entre 650. Un importe confirmado por administración tiene prioridad.',
 'Comisión tutora':'En Salsa se calcula sobre el bono de agencia. El mínimo de la streamer no determina la comisión. Consulta las otras fórmulas en Cómo se calculan los resultados.',
 'Producción total':'Suma de las monedas registradas en Salsa para el equipo y cierre elegidos. Se cobra desde 19.500 monedas. Sin cobro no significa deuda pendiente.',
 'Activas sin cobro':'Streamers de Salsa con monedas positivas y sin cobro en ese cierre. Pulsa para verlas, incluidas las que dejaron de cobrar.',
 'Retención':'De las personas que cobraron la semana anterior, cuántas volvieron a cobrar en la actual.',
 'Nuevas con cobro':'Ingresaron de lunes a domingo y cobraron esa misma semana. Las fechas de ingreso faltantes no se cuentan.',
 'Detalle y seguimiento':'Elige un filtro o busca una streamer. Pulsa su nombre para ver la ficha y añadir observaciones. Los filtros de producción y cobro pueden coincidir.',
 'Sorteo mensual':'Solo aparecen quienes cobraron en cada semana del mes seleccionado. Las cuentas vinculadas cuentan como una persona, incluso si cambió de aplicación.',
 'Constancia mensual':'Se admite una semana sin cobro para la constancia. Revisa los avisos de cierres incompletos.',
 'Resultados por aplicación':'Antes y Ahora indican cuántas cuentas cobraron. Con cobro suma su resultado en la unidad indicada. Diferencia con cobro compara esa suma con la del cierre anterior.'
};
function info(label){
 return `<button type="button" class="info-tip" aria-label="Ayuda sobre ${label}" data-help="${label}" aria-expanded="false">i</button>`;
}
const bubble=document.createElement('div');
bubble.id='panel-tip';bubble.setAttribute('role','tooltip');bubble.hidden=true;document.body.append(bubble);
let owner,pinned=false;
function hideTip(){
 if(owner){owner.setAttribute('aria-expanded','false');owner.removeAttribute('aria-describedby')}
 bubble.hidden=true;owner=null;pinned=false;
}
function showTip(button){
 if(owner===button)return;
 hideTip();owner=button;
 bubble.textContent=tips[button.dataset.help];bubble.hidden=false;
 button.setAttribute('aria-expanded','true');button.setAttribute('aria-describedby',bubble.id);
 const r=button.getBoundingClientRect(),w=bubble.offsetWidth,h=bubble.offsetHeight;
 bubble.style.left=Math.max(10,Math.min(innerWidth-w-10,r.left+r.width/2-w/2))+'px';
 bubble.style.top=(r.bottom+h+10<innerHeight?r.bottom+6:Math.max(6,r.top-h-6))+'px';
}
document.addEventListener('pointerover',e=>{if(e.pointerType==='mouse'&&e.target.matches('.info-tip')&&!pinned)showTip(e.target)});
document.addEventListener('pointerout',e=>{
 if(owner && !pinned && (e.target===owner||e.target===bubble))setTimeout(()=>{
  if(owner&&!pinned&&!bubble.matches(':hover')&&!owner.matches(':hover,:focus'))hideTip();
 },180);
});
document.addEventListener('focusin',e=>{if(e.target.matches('.info-tip'))showTip(e.target);else hideTip()});
document.addEventListener('click',e=>{
 if(e.target.matches('.info-tip')){
  if(owner===e.target&&pinned)hideTip();
  else{showTip(e.target);pinned=true}
 }else if(e.target!==bubble)hideTip();
});
document.addEventListener('keydown',e=>{if(e.key==='Escape')hideTip()});
document.addEventListener('scroll',hideTip,true);
window.addEventListener('resize',hideTip);
function weeklyPayment(b,previousPay,currentPay,payDelta){
 const label=payment(b);
 if(payDelta==null)return label;
 const direction=payDelta>0?'gain':payDelta<0?'loss':'';
 const change=payDelta===0?'Sin cambio':(payDelta>0?'+':'−')+money(Math.abs(payDelta));
 return (currentPay===0?'Sin cobro':label)+'<small>Antes '+money(previousPay)+'</small><small class="'+direction+'">'+change+'</small>';
}
function changeCell({delta,percent,reason}){
 if(delta==null)return esc(reason);
 return `<span class="${delta>0?'gain':delta<0?'loss':''}">${diff(delta)}${percent==null?'<small>Anterior en cero</small>':'<small>'+diff(percent)+' %</small>'}</span>`;
}
function production(p){
 const s=p.salsa;
 if(!s?.reported)return '';
 const share=s.total?100*s.paid/s.total:0;
 const part=n=>s.total?' · '+num(Math.round(10000*n/s.total)/100)+' %':'';
 return `<article class="coins">
 <div class="row"><h2>Producción total · Salsa ${info('Producción total')}</h2><strong>${num(s.total)} monedas</strong></div>
 <div class="coin-bar" aria-hidden="true"><i style="width:${share}%"></i></div>
 <div class="row"><span>Monedas con cobro <b>${num(s.paid)}</b>${part(s.paid)}</span>
 <span>Monedas sin cobro <b>${num(s.unpaid)}</b>${part(s.unpaid)}</span>
 <div><button data-filter="Activas sin cobro">Activas sin cobro · ${p.counts['Activas sin cobro']}</button> ${info('Activas sin cobro')}</div></div>
 </article>`;
}

let reopenReview;
const reviewCases=new WeakMap();
function reviewStrip(p){
 const types=[['reviewReturns','Posibles reintegros',p.returnChecks],['reviewSalsa','Posibles cobros duplicados en Salsa',p.salsaChecks],['reviewPhones','Teléfonos',p.identityChecks],['reviewIds','ID coincidentes',p.idChecks],['reviewDates','Fechas de ingreso',p.noDate]].filter(x=>x[2]);
 if(!types.length)return '';
 return `<section class="reviewDesk">
 <div class="reviewBar"><h3>${data.admin?'Revisiones pendientes':'Por revisar en mi equipo'}</h3>
 ${types.map(([id,text,count])=>`<button type="button" data-review="${id}" aria-expanded="false" aria-controls="caseList">${text} <b>${count}</b></button>`).join('')}</div>
 <div id="caseList" hidden></div></section>`;
}
function caseRow(group,kind){
 const r=group[0],date=kind==='date';
 const name=group.length>2?esc(title(r))+' y '+(group.length-1)+' más':group.map(x=>esc(title(x))).join(' · ');
 const key=date?(r.JOINED?dateLabel(r.JOINED):'Sin fecha'):kind==='id'?'ID '+esc(r.SID):esc(r.PHONE);
 const apps=[...new Set(group.map(x=>esc(x.APP)))].join(' · ');
 const team=[...new Set(group.map(x=>esc(x.TEAM||'Sin asignar')))].join(', ');
 const slot=remember(r).index;
 reviewCases.set(r,{group,kind});
 return `<div class="caseRow"><span>${key}</span><div><b>${name}</b><small>${apps} · ${team}</small></div>
 <button type="button" data-index="${slot}" data-case aria-label="Revisar ${name}">Revisar <span aria-hidden="true">›</span></button></div>`;
}
function dateItems(p){
 return p.items.map(r=>caseRow([r],'date')).join('')||'<p>Sin resultados para esta selección.</p>';
}
function phoneItems(p,byId=false,salsa=false,returns=false){
 return p.items.map(group=>caseRow(group,returns?'return':salsa?'salsa':byId?'id':'phone')).join('')||'<p>Sin resultados para esta selección.</p>';
}
function openCase(btn){
 const record=data.rows[btn.dataset.index],entry=reviewCases.get(record);
 if(!entry)return;
 const {group,kind}=entry,date=kind==='date',r=group[0];
 const dlg=document.createElement('dialog');
 dlg.id='reviewDialog';
 dlg.setAttribute('aria-labelledby','caseTitle');
 const duplicate=kind==='salsa',rejoin=kind==='return';
 const caption=date?'Fecha de ingreso':kind==='id'?'ID coincidente · '+esc(r.SID):'Teléfono compartido · '+esc(r.PHONE);
 dlg.innerHTML=`<div class="row"><small>${caption}</small><button type="button" aria-label="Cerrar revisión">Cerrar</button></div>
 <h2 id="caseTitle">${date?'Corregir ingreso':rejoin?'¿Cambió de ID en '+esc(r.APP)+'?':'¿Son la misma persona?'}</h2>
 <p>${rejoin?'Selecciona los dos ID solo si confirmaste el cambio. La constancia se unifica en todos los cierres. Los pagos y las comisiones se conservan por separado.':duplicate?'Si es la misma persona, revisa los archivos con administración antes de pagar. Si son distintas, marca sus cuentas y confirma. Esta revisión no descuenta pagos ni comisiones.':group.filter(x=>x.APP==='SALSA'&&x.PAID).length>1?'Dos cuentas de Salsa con cobro comparten teléfono. Si son de una sola persona, revisa la nómina antes de pagar. ':''}${duplicate||rejoin?'':date?'Guarda la fecha real para este cierre y actualiza también el Excel.':'Marca las cuentas que quieres revisar. Para vincularlas, elige una por aplicación.'}</p>
 <form data-op="${date?'joinDate':rejoin?'rejoin':'reviewLink'}">
 ${group.map((x,i)=>`<label class="caseChoice">${date?'':`<input type="checkbox" value="${i}">`}
 <span><b>${esc(title(x))}</b><small>${esc(x.TEAM||'Sin asignar')} · ID ${esc(x.SID)}</small>${rejoin?'<small>Ingreso: '+(x.JOINED?dateLabel(x.JOINED):'Sin fecha')+' · '+(x.PAID?'Cobró':'Sin cobro')+'</small>':duplicate?'<small>Pago '+money(x.USD)+' · Comisión '+commission(x,x.APP)+'</small>':''}</span><em>${esc(x.APP)}</em></label>`).join('')}
 ${date?`<label>Fecha anterior al cierre del ${dateLabel(r.W)}<input type="date" name="joined" required max="${shift(r.W,-1)}"></label>`:'<small aria-live="polite"></small>'}
 <p role="alert" hidden></p>${submit(date?'Guardar fecha':'Vincular cuentas')}${date?'':'<button type="submit" data-different>Son personas diferentes</button>'}</form>`;
 document.body.append(dlg);
 dlg.onclose=()=>dlg.remove();
 dlg.querySelector('button').onclick=()=>dlg.close();
 const form=dlg.querySelector('form');
 form.caseOrigin=btn.closest('[data-list]')?.dataset.list;
 form.account=r;
 if(!date){
  const checks=[...form.querySelectorAll('input')];
  form.onchange=()=>{
   const selected=checks.filter(x=>x.checked).map(x=>group[x.value]);
   form.selection=selected;
   const n=selected.length,apps=new Set(selected.map(x=>x.APP)).size,people=new Set(selected.map(x=>x.PERSON)).size;
   const link=form.querySelector('.primary'),different=form.querySelector('[data-different]');
   if(rejoin){
    const both=n===2&&selected.every(x=>x.PAID);
    link.disabled=n!==2||people!==2||both;
    link.textContent='Confirmar reintegro';
    different.disabled=n!==2||people!==2;
    form.querySelector('[role=alert]').hidden=true;
    form.querySelector('[aria-live]').textContent=n!==2?'Selecciona dos ID.':people===1?'Ya están vinculados.':both?'Ambos ID cobraron en este cierre. Revisa los pagos antes de vincular.':'Comprueba la identidad. Compartir teléfono no basta para confirmar un reintegro.';
    return;
   }
   link.hidden=duplicate;
   if(duplicate)link.style.display='none';
   link.disabled=n<2||apps!==n||people<2;
   different.disabled=n<2||(apps<2&&!selected.every(x=>x.APP==="SALSA"&&x.PAID))||people!==n||n>50;
   link.textContent=n>1?'Vincular '+n+' cuentas':'Vincular cuentas';
   form.querySelector('[role=alert]').hidden=true;
   form.querySelector('[aria-live]').textContent=n<2?'Selecciona al menos dos cuentas.':
    people===1?'Estas cuentas ya están vinculadas.':
    apps===1?'Si hubo cambio de ID, administración debe revisarlo en Posibles reintegros.':
    apps<n?'Hay dos cuentas de la misma aplicación. Revisa primero el posible reintegro.':
    people<n?'Algunas cuentas ya están vinculadas. Se sumarán las demás.':
    'La vinculación abarca todos los cierres. Cada cuenta conserva su historial.';
  };
  form.onchange();
 }
 dlg.showModal();
}
document.addEventListener('click',e=>{
 const btn=e.target.closest('[data-case]');
 if(btn)openCase(btn);
});
function bindReviews(){
 const saved=reopenReview;reopenReview=null;
 const host=el('caseList'),buttons=[...document.querySelectorAll('[data-review]')];
 for(const btn of buttons){
  btn.onclick=()=>{
   const id=btn.dataset.review,close=btn.getAttribute('aria-expanded')==='true';
   buttons.forEach(b=>b.setAttribute('aria-expanded',String(!close&&b===btn)));
   releaseRows(host);host.replaceChildren();host.hidden=close;
   if(close)return;
   const help=id==='reviewSalsa'?'Estos casos también aparecen en Teléfonos. Verifica los ID antes de liquidar.':id==='reviewDates'?'Revisa las fechas ausentes o posteriores a la semana.':'Una coincidencia no confirma la identidad. Abre un caso para comparar las cuentas.';
   host.innerHTML=`<div class="caseTools"><span>${help}</span><input type="search" aria-label="Buscar nombre o ID" placeholder="Buscar nombre o ID"></div><div id="${id}" data-list="${id}"></div>`;
   const list=pager(id,id,id==='reviewDates'?dateItems:p=>phoneItems(p,id==='reviewIds',id==='reviewSalsa',id==='reviewReturns'),{},10);
   host.querySelector('input').oninput=delaySearch(q=>list.reset({q}));
  };
  if(saved===btn.dataset.review)btn.click();
 }
}
function weeklyHeader(p){
 const c=p.counts,change=p.ready?diff(c.Cobraron-p.previous):'Pendiente';
 const salsa=p.summary.find(s=>s[0]==='SALSA');
 const max=Math.max(1,...p.trend.map(x=>x[1]));
 const link=(k,label=k)=>`<button type="button" data-filter="${k}"><span>${label}</span><b>${num(c[k])}</b><span aria-hidden="true">›</span></button>`;
 const trend=p.trend.map(([d,n])=>`<div><b>${n==null?'S/C':num(n)}</b><i style="height:${(n||0)*50/max}px"></i><small>${d.slice(8)}/${d.slice(5,7)}</small></div>`).join('');
 const hasCommission=p.summary.some(s=>typeof s[9]==='number');
 return `<section class="weekHero">
 <div class="weekLead"><small>${esc(data.admin?team||'Todos los equipos':data.team)} · ${esc(app||'Todas las aplicaciones')}</small>
 <h2>${p.hasRows?num(c.Cobraron)+' '+(c.Cobraron===1?'streamer cobró':'streamers cobraron'):'Sin cierre publicado'} ${info('Personas')}</h2>
 <p>${dateLabel(shift(week,-7))} – ${dateLabel(shift(week,-1))}</p>
 <div>${p.ready?`<b>${change}</b> frente al cierre del ${dateLabel(shift(week,-7))}`:'Comparación pendiente'} · ${num(p.accounts)} ${p.accounts===1?'cuenta con cobro':'cuentas con cobro'}</div></div>
 <div class="weekTrend"><span>Streamers con cobro · Últimos cierres ${info('Chicas que cobraron')}</span><div>${trend}</div>${p.trend.some(x=>x[1]==null)?'<small>S/C · Sin corte disponible</small>':''}</div>
 </section>
 ${p.missing.length||p.prior.length?`<details class="weekWarning"><summary>Cierre provisional · Ver cargas pendientes</summary>${p.missing.length?'<p>Este cierre · '+esc(p.missing.join(' / '))+'</p>':''}${p.prior.length?'<p>Cierre anterior · '+esc(p.prior.join(' / '))+'</p>':''}</details>`:''}
 <section class="weekFigures">
 <div><span>Retención ${info('Retención')}</span><b>${p.ready?ratio(p.retained,p.previous):'Pendiente'}</b><small>${p.ready?p.retained+' de '+p.previous+' repitieron cobro':'Faltan cierres comparables'}</small></div>
 <div><span>Nuevas con cobro ${info('Nuevas con cobro')}</span><b>${ratio(c['Nuevas con cobro'],c.Nuevas)}</b><small>${c['Nuevas con cobro']} de ${c.Nuevas} nuevos ingresos</small></div>
 <div><span>Pagos de streamers</span><b>${p.hasRows?money(p.income):'Sin corte'}</b><small>${p.pendingAmounts?num(p.pendingAmounts)+' pendientes de confirmar':'Total con importe disponible'}</small></div>
 <div><span>${data.admin?'Comisiones asignadas':'Mi comisión'}</span><b>${hasCommission?money(p.commission):'Sin liquidar'}</b><small>Según el filtro seleccionado</small></div>
 </section>
 ${reviewStrip(p)}
 <section class="weekActions">
 <div><h3>Para seguimiento</h3>
 ${p.ready?link('Dejó de cobrar','Dejaron de cobrar')+link('Dos semanas sin cobrar')+link('Cobró en otra aplicación','Cobraron en otra aplicación'):'<p>Las bajas se muestran con dos cierres comparables.</p>'}
 ${link('Nuevas sin cobro')}${salsa?link('Activas sin cobro','Con monedas sin cobro · Salsa'):''}</div>
 <div><h3>Resultados del equipo</h3>${link('Cobraron','Todas con cobro')}${link('Nuevas','Nuevos ingresos')}${link('Nuevas con cobro')}${link('Mejoró','Mejoraron')}${link('Disminuyó','Disminuyeron')}</div>
 </section>
 <details class="weekBreakdown"><summary>Resultados por aplicación y comisiones</summary>
 ${p.teams.length?`<details class="team-results"><summary>Rendimiento por tutora</summary>${table(['Tutora','Cobraron antes','Cobraron ahora','Retención','Comisión'],p.teams.map(([t,a,b,n,v])=>[esc(t),p.ready?a:'Pendiente',b??'Sin carga',p.ready?ratio(n,a):'Pendiente',v==null?'Sin liquidar':money(v)]))}</details>`:''}
 ${production(p)}
 ${c['Revisar cobros simultáneos']?'<button class="returnSummary" data-filter="Revisar cobros simultáneos">Revisar cobros simultáneos · '+num(c['Revisar cobros simultáneos'])+' personas con varios ID pagados en una aplicación</button>':''}
 <div class="weekApps"><article><h2>Resultados por aplicación ${info('Resultados por aplicación')}</h2>
 <p class="metric-guide"><button class="link" data-filter="Ingresos por aplicación">Ingresos por aplicación · ${c['Ingresos por aplicación']}</button> · <button class="link" data-filter="Reintegros">Reintegros · ${c.Reintegros||0}</button> · Un cambio de ID confirmado no cuenta como ingreso nuevo. Los nuevos ingresos de la agencia se cuentan por persona según el historial disponible.</p>
 <p class="metric-guide">${p.summary.length>1?'Las cuentas vinculadas cuentan una sola vez. Una streamer con cuentas sin vincular puede aparecer más de una vez. ':''}${salsa?'En Salsa, «Mejoró» y «Disminuyó» comparan monedas. Pago streamer compara dólares cuando hay datos en ambos cierres.':''}</p>
 ${table(summaryHeads,p.summary.map(row=>row.map((v,i)=>i===9&&typeof v==='number'?money(v):[3,7].includes(i)?diff(v):typeof v==='string'?esc(v):num(v))))}
 ${salsa?.[3]!=null?`<div class="priorities"><b>Pago en Salsa · USD</b>${['Cobró más en Salsa','Cobró menos en Salsa'].map(k=>`<button data-filter="${k}">${k} · ${c[k]}</button>`).join('')}</div>`:''}
 <div class="settlement"><b>Pagos de streamers</b>
 ${p.salsaCalculated?`<p>Salsa · ${money(p.salsaCalculated)}</p>`:''}
 ${p.reportedCount?`<p>Reportados o confirmados · ${money(p.reported)}</p>`:''}
 ${p.summary.some(row=>row[0]==='OLIVE')?`<p>Olive · Pagos reportados · ${money(p.calculated)}</p>`:''}
 ${p.summary.length>1?`<p><b>Total de pagos con importe · ${money(p.income)}</b></p>`:''}
 ${p.pendingAmounts?`<button data-filter="Importes pendientes">Revisar ${p.pendingAmounts} importes por confirmar</button><small>Falta confirmar el valor en USD. Esto no significa que el pago esté atrasado.</small>`:''}</div>
 ${p.summary.some(s=>typeof s[9]==='number')?`<p>${data.admin&&salsa?'Agencia Salsa · '+money(p.agency)+' &nbsp; ':''}Total de comisiones asignadas · <b>${money(p.commission)}</b></p>`:''}
 ${data.admin&&p.unassigned?`<p class="notice">Cobros sin tutora asignada: <b>${p.unassigned}</b>. Revisa Control de nómina para incluirlos en el cálculo de comisiones.</p>`:''}
 <details><summary>Cómo se calculan los resultados</summary>
 <p>En Salsa se cobra desde 19.500 monedas. El pago individual se calcula dividiendo las monedas entre 650, salvo que haya un importe confirmado por administración. La comisión se aplica sobre el bono de agencia. En LiveJoy se aplican a los ingresos los dos porcentajes del cierre (por defecto, 12 % y 40 %). En Olive se cobra desde 20.000 puntos canjeables. El pago y la tasa se toman del reporte del cierre. La tasa puede variar incluso dentro de un mismo nivel. Para la comisión se aplica el porcentaje de la tutora al 10 % de las monedas y se añade un tercio del bono. Superlive requiere confirmar el pago y definir la comisión.</p>
 <p>${p.noDate} cuentas sin fecha de ingreso. El primer cobro observado depende del historial visible. Los nuevos ingresos se cuentan de lunes a domingo.</p></details></article>
 </div>
 ${p.superlive.length?`<article><h2>Producción de Superlive</h2>${table(['Streamer','Acumulado','Diamantes de la semana','Estimación USD','Pago confirmado'],p.superlive.map(r=>{
 const d=r.PRIOR==null?null:r.PRODUCTION-r.PRIOR;
 return [pageTitle(r),num(r.PRODUCTION),d<0?'Revisar reinicio':num(d),d==null?'Falta corte anterior':d<0?'Revisar reinicio':money(d/r.RATE),money(r.USD)]
 }))}</article>`:''}</details>`;
}
function weekly(){
 el('view').innerHTML=`<div class="weekDesk"><div id="weeklyHeader"></div><article id="detailList"><div class="row"><h2>Detalle y seguimiento ${info('Detalle y seguimiento')}</h2>${download}</div>
 <div class="filters"><label>Mostrar<select id="state"></select></label>${input('search','Buscar nombre o ID','search','value="'+esc(search)+'"')}</div><button type="button" id="weekLayout" aria-pressed="false">Ver tabla y ordenar</button> <button class="weekClear" type="button" hidden>Limpiar filtros</button><div id="list"></div></article></div>`;
 const state=el('state'),box=document.querySelector('input[name=search]');
 const layout=el('weekLayout');
 layout.onclick=()=>{
  const wide=el('list').classList.toggle('weekWide');
  layout.setAttribute('aria-pressed',String(wide));
  layout.textContent=wide?'Ver por streamer':'Ver tabla y ordenar';
 };
 const clear=el('detailList').querySelector('.weekClear');
 clear.onclick=()=>{filter=search=box.value='';state.selectedIndex=0;reset()};
 const reset=()=>pages.reset({filter,q:search});
 const pages=pager('list','week',p=>{
  if(!state.options.length){
   el('weeklyHeader').innerHTML=weeklyHeader(p);bindReviews();
   state.innerHTML=options(['Con actividad o seguimiento','Todas',...Object.keys(p.counts)],filter);
   for(const opt of state.options)if(opt.textContent==='Nuevas'){opt.value='Nuevas';opt.textContent='Nuevos ingresos'}
   document.querySelectorAll('[data-filter]').forEach(btn=>btn.onclick=()=>{
    filter=btn.dataset.filter;box.value=search='';state.value=filter;reset();el('detailList').scrollIntoView({block:'start'});
   });
  }
  clear.hidden=!filter&&!search;
  document.querySelectorAll('[data-filter]').forEach(btn=>{
   btn.classList.toggle('selected',filter===btn.dataset.filter);
   btn.setAttribute('aria-pressed',String(filter===btn.dataset.filter));
  });
  if(!p.items.length)return '<p class="noteEmpty">No hay registros para esta selección.</p>';
  return '<p class="muted">'+num(p.total)+' registros · Abre el nombre para ver la ficha. La descarga incluye todas las páginas filtradas.</p>'+table(['Streamer','Tutora','Aplicación','Estado','Anterior','Actual','Cambio','Unidad','Pago streamer','Comisión tutora'],p.items.map(({r,a,b,state,delta,percent,reason,activity,twoWeeks,stoppedHere,previousPay,currentPay,payDelta})=>[pageTitle(r),esc(r.TEAM||'Por asignar'),r.APP,badge(state)+(stoppedHere?'<small>Activa en otra aplicación</small>':activity&&!b?.PAID?'<small>General · '+esc(activity)+'</small>':'')+(twoWeeks?'<small><b>Dos semanas sin cobrar</b></small>':''),num(a&&value(a)),num(b&&value(b)),changeCell({delta,percent,reason}),unit(r),weeklyPayment(b,previousPay,currentPay,payDelta),commission(b,r.APP)]));
 },{filter,q:search});
 state.onchange=()=>{filter=state.selectedIndex?state.value:'';search=box.value.trim();reset()};
 box.oninput=delaySearch(q=>{search=q;reset()});
 exportRequest=async()=>weeklyFile(await pages.all({filter,q:box.value.trim()}));
}

function steady(raffle=false){
 const selectedApp=raffle?'':app,selectedTeam=raffle?'':team;
 const monthFor=w=>shift(w,-4).slice(0,7);
 const months=[...new Set(data.weeks.map(monthFor))];
 const month=monthFor(week);
 let start=month+'-01';
 while(new Date(start+'T00:00:00Z').getUTCDay()!==4)start=shift(start,1);
 const n=shift(start,28).slice(0,7)===month?5:4;
 const days=Array.from({length:n},(_,i)=>shift(start,4+7*i));
 const monthName=new Date(month+'-01T12:00:00').toLocaleDateString('es-CO',{month:'long',year:'numeric'});
 const heads=['Streamer','Tutora al cierre','Semanas con cobro',...days.map(d=>dateLabel(shift(d,-7))+' – '+dateLabel(shift(d,-1)))];
 const gaps=days.flatMap(d=>coverageFor(d,selectedApp,selectedTeam).missing.map(m=>dateLabel(d)+' · '+m));
 const short=d=>new Date(d+'T12:00:00').toLocaleDateString('es-CO',{day:'numeric',month:'short'});
 el('view').innerHTML=`<article class="monthDesk ${raffle?'raffleDesk':''}">
 <div class="monthTop"><div><h2>${raffle?'Sorteo mensual '+info('Sorteo mensual'):'Constancia mensual '+info('Constancia mensual')}</h2>
 <label>Mes del informe<select id="month">${months.map(m=>`<option value="${m}" ${month===m?'selected':''}>${new Date(m+'-01T12:00:00').toLocaleDateString('es-CO',{month:'long',year:'numeric'})}</option>`).join('')}</select></label></div>${download}</div>
 <div id="monthSummary"></div>
 ${raffle?'':`<details class="monthRules"><summary>Cómo se cuentan las ${n} semanas de ${monthName}</summary>
 <p>Para el mes seleccionado, se considera constante a quien cobró al menos ${n-1} semanas. Cada semana cuenta una vez entre las cuentas vinculadas.</p>
 <p>Cada semana pertenece al mes en que transcurren al menos cuatro días. La tutora se determina al cierre del mes.</p></details>`}
 <div class="monthSearch"><h3>${raffle?'Participantes':'Detalle por streamer'}</h3>${input('monthlyQuery','Buscar nombre o ID','search','placeholder="Nombre o ID"')}</div>
 <div id="monthlyRows"></div></article>`;
 let choice='';
 el('month').onchange=e=>{week=data.weeks.find(w=>monthFor(w)===e.target.value);render()};
 function warnings(p){
  const coverage=Object.values(p.coverage).flat();
  const absent=days.filter(d=>!coverage.includes(d));
  const partial=Object.keys(p.coverage).filter(a=>p.coverage[a].length<n);
  return [...(selectedApp?['Solo se muestran los cobros de '+selectedApp+'. Selecciona todas las aplicaciones para revisar la constancia general.']:[]),...(absent.length?['Faltan cierres del '+absent.map(dateLabel).join(', ')+'. El resultado aún no se puede confirmar.']:partial.length?['Faltan cortes de '+partial.join(', ')+'.']:[]),...gaps,
   ...(p.unassigned?[p.unassigned+' cobros sin asignar en el mes.']:[]),
   ...(p.identityChecks?[p.identityChecks+' teléfonos compartidos requieren verificación.']:[]),
   ...(p.unconfirmed?[p.unconfirmed+' pagos o importes por confirmar.']:[])];
 }
 const pages=pager('monthlyRows','month',p=>{
  const total=Object.entries(p.totals);
  const count=total.reduce((v,[,x])=>v+x,0),alerts=warnings(p),pending=alerts.length>0;
  const expanded=el('monthSummary').querySelector('.monthAttention')?.open;
  const byTeam=el('monthSummary').querySelector('.monthTeams')?.open;
  const covered=new Set(Object.values(p.coverage).flat());
  const metric=(id,name,value,desc)=>`<button type="button" data-draw="${id}" aria-pressed="${id===choice}"><span>${name}</span><strong>${num(value)}</strong><small>${desc}</small></button>`;
  el('monthSummary').innerHTML=`
   ${raffle?`<div class="raffleBanner">
   <svg viewBox="0 0 100 100" fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="50" cy="50" r="46" stroke-dasharray="1 4"/><circle cx="50" cy="50" r="40" opacity=".45"/><path stroke-width="2" d="M32 28h36c0 17-4 30-18 34-14-4-18-17-18-34ZM32 33H22q1 18 15 18m31-18h10Q77 51 63 51M50 62v9m-12 4h24M43 71h14"/><path fill="currentColor" d="m50 34 2.4 5 5.6.8-4 4 .9 5.6L50 47l-5 2.4 1-5.6-4-4 5.6-.8Z"/></svg>
   <div><small>${esc(monthName)}</small><div class="raffleTotal"><strong>${num(p.eligible)}</strong> ${p.eligible===1?'participante':'participantes'}</div>
   <p>Cobro en las ${n} semanas · Todas las aplicaciones</p></div>
   <span>${pending?'Lista provisional':'Mes completo'}</span></div>`:''}
   ${alerts.length?`<details class="monthAttention" ${expanded?'open':''}><summary>Ver pendientes del mes</summary><ul>${alerts.map(x=>'<li>'+esc(x)+'</li>').join('')}</ul></details>`:''}
   ${raffle?'':`<div class="monthMetrics" role="group" aria-label="Filtrar por semanas con cobro">
    ${metric('','Constantes',count,'Al menos '+(n-1)+' semanas')}
    ${metric('eligible','Mes completo',p.eligible,n+' de '+n+' semanas')}
    ${metric('partial','Una semana menos',count-p.eligible,(n-1)+' de '+n+' semanas')}
   </div>
   ${total.length?`<details class="monthTeams" ${byTeam?'open':''}><summary>Constantes por tutora al cierre</summary>${table(['Tutora','Constantes'],total.map(([t,v])=>[esc(t),v]))}</details>`:''}`}`;
  if(raffle){
   if(!p.items.length)return '<p class="noteEmpty">No hay participantes para este mes o esta búsqueda.</p>';
   return `<div class="rosterList"><div class="rosterHead"><span>Streamer</span><span>Tutora al cierre</span><span>Aplicaciones con cobro</span><span>Semanas</span></div>${p.items.map(x=>{
    const apps=[...new Set(x.days.flat().filter(r=>!r.hidden).map(r=>r.APP))];
    return `<button type="button" class="rosterPerson" data-id="${remember(x.r).index}">
     <span class="rosterName"><span aria-hidden="true">${monogram(title(x.r))}</span><span>${esc(title(x.r))}<small>${esc(x.r.APP)} · ID ${esc(x.r.SID)}</small></span></span>
     <span class="rosterOwner">${esc(x.owner)}</span>
     <span class="rosterApps">${apps.map(a=>'<span>'+esc(a)+'</span>').join('')}</span>
     <span class="rosterWeeks">✓ ${x.count} de ${n}</span><span class="rosterArrow" aria-hidden="true">›</span></button>`;
   }).join('')}</div>`;
  }
  el('monthSummary').querySelectorAll('[data-draw]').forEach(btn=>btn.onclick=()=>{
   choice=btn.dataset.draw;
   pages.reset({draw:choice});
  });
  if(!p.items.length)return '<p class="noteEmpty">No hay streamers para esta selección. Revisa el mes, los filtros o la búsqueda.</p>';
  const cell=(list,i)=>list.length?list.map(r=>r.hidden?'✓ Cobró':action(remember(r),'✓ '+esc(r.APP))).join(' '):
    !covered.has(days[i])?'Falta cierre':alerts.length?'Sin registro':'Sin cobro';
  return '<div class="monthMatrix">'+table(['Streamer','Tutora al cierre','Semanas con cobro',...days.map((d,i)=>'S'+(i+1)+' · '+short(shift(d,-7))+' – '+short(shift(d,-1)))],p.items.map(x=>[
    pageTitle(x.r),esc(x.owner),`<span class="monthBadge ${x.count===n?'full':''}">${x.count} de ${n}</span>`,
    ...x.days.map((list,i)=>`<div class="monthWeek"><small>${short(shift(days[i],-7))} – ${short(shift(days[i],-1))}</small>${cell(list,i)}</div>`)]))+'</div>';
 },{week:days[n-1],app:selectedApp,team:selectedTeam,draw:raffle?'eligible':''});
 document.querySelector('[name=monthlyQuery]').oninput=delaySearch(q=>pages.reset({q}));
 exportRequest=async()=>{
  const p=await pages.all({q:document.querySelector('[name=monthlyQuery]').value.trim()}),alert=warnings(p);
  if(raffle){
   const rows=annotated([['Streamer','ID de referencia','Aplicación de referencia','Tutora al cierre','Mes','Semanas con cobro'],...p.selection.map(x=>[title(x.r),x.r.SID,x.r.APP,x.owner,monthName,x.count])],alert);
   return {csv:rows,provisional:alert.length>0,sheets:[{name:'Participantes',rows}]};
  }
  const csv=[['Streamer','ID de referencia',...heads.slice(1)],...p.selection.map(x=>[title(x.r),x.r.SID,x.owner,x.count+' de '+n,...x.days.map(list=>list.map(r=>r.APP).join(', '))])];
  const report=annotated(csv,alert);
  return {csv:report,provisional:alert.length>0,sheets:[{name:'Constancia',rows:report},{name:'Equipos',rows:[['Tutoras','Personas constantes'],...Object.entries(p.totals),['Cobertura',alert.length?'Provisional':n+' cierres'],...alert.map(m=>[m])]}]};
 };
}
const reviewNames={rejoin:'Reintegro o cambio de ID',link:'Cuentas vinculadas',different:'Personas diferentes',resolve:'Asignación de tutora',unlink:'Cuenta desvinculada'};
let reviewState={open:false,q:'',kind:'',page:1};
function displayReviewTime(value){
 return value?String(value).slice(0,16).replace('T',' ').replace(/^(\d{4})-(\d{2})-(\d{2})/,'$3/$2/$1'):'';
}
function reviewHistory(){
 const box=el('reviewHistory'),list=el('reviewHistoryList'),q=el('historyQuery'),kind=el('historyKind');
 let serial=0;
 q.value=reviewState.q;kind.value=reviewState.kind;
 async function load(page){
  const token=++serial;
  Object.assign(reviewState,{q:q.value.trim(),kind:kind.value,page});
  list.setAttribute('aria-busy','true');
  try{
   const p=await api('reviews?'+new URLSearchParams({page,q:reviewState.q,kind:reviewState.kind}));
   if(!p||token!==serial||!box.isConnected)return;
   reviewState.page=p.page;
   list.innerHTML=p.total?('<div class="row"><small>'+num(p.total)+' decisiones · Hora de Colombia</small><div class="historyNav"><button type="button" data-go="'+(p.page-1)+'" '+(p.page===1?'disabled':'')+'>Anterior</button> '+p.page+' / '+p.pages+' <button type="button" data-go="'+(p.page+1)+'" '+(p.page===p.pages?'disabled':'')+'>Siguiente</button></div></div>'+
    p.items.map((x,i)=>`<div class="historyEntry"><div><b>${esc(reviewNames[x.KIND])}</b><small>${x.CLOSED_ON?'Cierre del '+dateLabel(x.CLOSED_ON):'Todos los cierres'}</small></div>
    <div class="reviewAccounts">${esc(x.DESCRIPTION)}</div><div>${esc(x.AUTHOR)}<small>${displayReviewTime(x.DECIDED)}</small></div>
    ${x.REVERSED?`<div><b>Revertida</b><small>${esc(x.REVERSED_BY)} · ${displayReviewTime(x.REVERSED)}</small></div>`:`<button type="button" data-undo="${i}">Deshacer</button>`}</div>`).join('')):'<p class="muted">'+(q.value||kind.value?'No hay decisiones que coincidan con los filtros.':'Las próximas decisiones aparecerán aquí.')+'</p>';
   list.onclick=async e=>{
    const btn=e.target.closest('button');if(!btn||btn.disabled)return;
    if(btn.dataset.go)return load(Number(btn.dataset.go));
    const x=p.items[Number(btn.dataset.undo)];if(!x)return;
    const effect={rejoin:'Se restaurarán los vínculos anteriores sin modificar los pagos.',link:'Se restaurarán los vínculos anteriores y se volverá a calcular la constancia.',unlink:'Se recuperará el vínculo anterior para todos los cierres.',different:'Las cuentas seguirán separadas. Si coinciden, volverán a aparecer para revisión.',resolve:'El panel y el histórico recuperarán la asignación anterior de este cierre. Si no había una, la comisión quedará pendiente hasta resolver el conflicto.'};
    if(!confirm('¿Deshacer esta decisión?\n\n'+x.DESCRIPTION+'\n\n'+effect[x.KIND]))return;
    btn.disabled=true;
    try{
     if(!await api('guardar',{op:'undoReview',seq:String(x.SEQ)}))return;
     await refresh();message('Decisión revertida.');
    }catch(err){message(err.message);btn.disabled=false}
   };
  }catch(err){if(token===serial)list.textContent=err.message}
  finally{if(token===serial)list.removeAttribute('aria-busy')}
 }
 box.ontoggle=()=>{reviewState.open=box.open;if(box.open)load(reviewState.page)};
 q.oninput=delaySearch(()=>load(1));kind.onchange=()=>load(1);
 box.open=reviewState.open;
}
let payrollState={};
function assign(){
 const check=coverageFor(week,app,'');
 const key=week+'|'+app;
 if(payrollState.key!==key)payrollState={key};
 const desk=payrollState;
 const groups={
  loads:['Resumen por tutora','Consulta las cargas de cada equipo y las cuentas que aparecen en el reporte.','M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z'],
  conflicts:['Conflictos de tutora','El mismo ID figura en varios equipos. Confirma quién recibe la comisión y vuelve a descargar la nómina.','M12 3 2 21h20L12 3Zm0 6v5m0 3v.2'],
  unassigned:['Sin tutora','El ID no coincide con los listados publicados. Verifica el ID y carga el Excel del equipo correcto.','M15 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM3 21v-2a6 6 0 0 1 6-6h4m5 1v7m-3.5-3.5h7'],
  amounts:['Pagos por confirmar','Abre la ficha para revisar el importe. En Superlive verifica el corte manual y en Olive el reporte de puntos.','M3 5h18v14H3zM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0ZM6 12h.1M18 12h.1'],
  dates:['Fechas de ingreso','Corrige la fecha de ingreso del cierre y actualiza también el Excel de la tutora.','M4 5h16v16H4zM8 3v4m8-4v4M4 10h16m-12 5h3'],
  suggest:['Teléfonos compartidos','Incluye todas las aplicaciones del cierre. Comprueba la identidad antes de vincular cuentas.','M9 15l6-6m-5-2 3-3a5 5 0 0 1 7 7l-3 3m-10-4-3 3a5 5 0 0 0 7 7l3-3']
 };
 const view=el('view');
 view.innerHTML=`<article class="payDesk">
 <div class="payHead"><div><span>Cierre del ${dateLabel(week)} · ${esc(app||'Todas las aplicaciones')}</span>
 <h2>Control de nómina ${info('Control de nómina')}</h2></div><div id="payProgress" aria-live="polite"></div></div>
 <div class="payGrid">
 <div class="payMenu" role="group" aria-label="Revisiones del cierre">
 ${Object.entries(groups).map(([id,[name,,path]])=>`<button type="button" data-check="${id}" aria-controls="payWork"><svg width="19" height="19" fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="1.6" viewBox="0 0 24 24" aria-hidden="true"><path d="${path}"/></svg><span>${name}</span><strong>${id==='loads'?check.loads.length:'…'}</strong></button>`).join('')}
 </div>
 <section id="payWork" aria-labelledby="payTitle"><h3 id="payTitle"></h3><p id="payHelp"></p>
 <div id="payPriority"></div>
 <label class="paySearch" hidden>Buscar por nombre o ID<input type="search" placeholder="Nombre o ID" autocomplete="off"></label>
 <div id="loadSummary"><div class="table-wait" role="status" aria-label="Consultando el cierre"></div></div><div id="issues"></div><div id="amounts"></div><div id="dates"></div><div id="suggest"></div>
 </section></div></article>
 <article><details id="reviewHistory"><summary>Revisiones resueltas</summary>
 <p>Decisiones registradas desde esta actualización, en todas las aplicaciones y cierres. Deshacer restaura el estado anterior en el panel.</p>
 <div class="filters"><label>Nombre, ID o tutora<input type="search" id="historyQuery" placeholder="Buscar decisiones"></label>
 <label>Decisión<select id="historyKind"><option value="">Todas</option>${Object.entries(reviewNames).map(([k,v])=>`<option value="${k}">${v}</option>`).join('')}</select></label></div>
 <div id="reviewHistoryList" aria-live="polite"></div></details></article>
 `;
 reviewHistory();
 const buttons=[...view.querySelectorAll('[data-check]')];
 const search=view.querySelector('.paySearch'),box=search.querySelector('input');
 const lists={},panes=['loadSummary','issues','amounts','dates','suggest'];
 const pane=id=>id==='loads'?'loadSummary':['conflicts','unassigned'].includes(id)?'issues':id;
 function select(id){
  desk.id=id;
  buttons.forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.check===id)));
  el('payTitle').textContent=groups[id][0];
  el('payHelp').textContent=groups[id][1];
  el('payPriority').hidden=id!=='loads';
  panes.forEach(k=>el(k).hidden=k!==pane(id));
  search.hidden=id==='loads';box.value='';
  if(pane(id)==='issues'&&lists.issues)lists.issues.reset({status:id,q:''});
  if(id==='amounts'&&!lists.amounts)lists.amounts=pager(id,id,p=>p.items.length?table(['Cuenta','Aplicación','Tutora','Producción'],p.items.map(r=>[pageTitle(r),r.APP,esc(r.TEAM||'Por asignar'),num(r.PRODUCTION)])):empty(p),{team:''});
  else if(id==='dates'&&!lists.dates)lists.dates=pager(id,id,p=>p.items.length?dateItems(p):empty(p),{team:''});
  else if(['dates','amounts','suggest'].includes(id)&&lists[id])lists[id].reset({q:''});
 }
 const empty=p=>`<p class="payEmpty">${box.value.trim()?'No hay coincidencias para esta búsqueda.':'No hay casos pendientes en esta categoría.'}</p>`;
 buttons.forEach(b=>b.onclick=()=>select(b.dataset.check));
 let timer;
 box.oninput=()=>{
  clearTimeout(timer);
  const id=desk.id;
  timer=setTimeout(()=>{if(box.isConnected&&desk.id===id)lists[pane(id)].reset({q:box.value.trim()})},250);
 };
 function overview(p){
  for(const id of ['unassigned','conflicts','dates','amounts'])view.querySelector('[data-check="'+id+'"] strong').textContent=num(p[id]);
  el('payProgress').innerHTML=p.payments?`<b>${num(p.assigned)} de ${num(p.payments)}</b> cuentas asignadas<progress aria-label="Cuentas asignadas" max="${p.payments}" value="${p.assigned}"></progress>`:'Sin cuentas reportadas';
  el('payPriority').innerHTML=[
   ['conflicts',p.conflicts,'Conflictos de tutora'],
   ['unassigned',p.unassignedPaid,'Sin tutora con cobro'],
   ['amounts',p.amounts,'Pagos por confirmar']
  ].filter(([,n])=>n).map(([id,n,label])=>`<button data-next="${id}">${label} <b>${num(n)} ›</b></button>`).join('');
  el('payPriority').querySelectorAll('button').forEach(b=>b.onclick=()=>select(b.dataset.next));
  el('loadSummary').innerHTML=(check.loads.length?table(['Tutora','En reporte','Cobraron','Cargas'],data.teams.map(t=>{
    const absent=check.platforms.filter(a=>!check.loads.some(c=>c.TEAM===t.TEAM&&c.APP===a));
    const state=!t.ACTIVE?'Inactiva':absent.length?'Revisar · '+esc(absent.join(', ')):'Recibidas';
    return [esc(t.TEAM),p.byTeam[t.TEAM]??0,p.paid[t.TEAM]??0,`<span class="payStatus ${!t.ACTIVE?'off':absent.length?'pending':''}">${state}</span>`];
  })):'<p class="payEmpty">No hay cargas para esta selección.</p>')+
  (check.missing.length?`<details><summary>Cargas por verificar · ${check.missing.length} aplicaciones</summary><p>Se revisan este cierre y el anterior. Confirma en cuáles participa cada equipo.</p>${check.missing.map(x=>'<p>'+esc(x)+'</p>').join('')}</details>`:'')+
  (p.repeated.length?`<details><summary>ID repetidos · ${p.repeated.length}</summary><p>Se contó una vez cada cuenta.</p>${table(['Tutora','Aplicación','ID'],p.repeated.map(x=>[esc(x.TEAM),esc(x.APP),esc(x.SID)]))}</details>`:'');
 }
 select(desk.id||'loads');
 lists.issues=pager('issues','issues',p=>{
  overview(p);
  if(!p.items.length)return empty(p);
  return p.items.map(r=>`<div class="payCase"><div>${pageTitle(r)}</div><div><b>${esc(r.APP)}</b><small>${r.PAID?'Con cobro':r.PRODUCTION==null?'Sin reporte':'Sin cobro confirmado'}</small></div>
  ${r.N>1?`<form data-op="resolve" data-index="${r.index}"><select name="team" required aria-label="Tutora de ${esc(title(r))}"><option value="">Elegir tutora</option>${options(p.claims.filter(c=>c.APP===r.APP&&c.SID===r.SID).map(c=>c.TEAM))}</select><button class="primary">Asignar</button></form>`:'<a href="/">Comparar archivos ›</a>'}</div>`).join('');
 },{team:'',status:desk.id==='unassigned'?'unassigned':'conflicts'},10);
 lists.suggest=pager('suggest','suggest',p=>{
  if(desk.id==='suggest'&&!box.value.trim()||view.querySelector('[data-check=suggest] strong').textContent==='…')view.querySelector('[data-check="suggest"] strong').textContent=num(p.total);
  return p.items.length?phoneItems(p):empty(p)},{team:'',app:''},10);
}
function notes(){
 const view=el('view');
 view.innerHTML=`<article class="noteDesk">
 <div class="noteIntro"><div><h2>Observaciones del equipo ${info('Observaciones del equipo')}</h2>
 <p>Historial de todas las semanas</p></div><button type="button" class="primary" id="addNote">＋ Nueva observación</button></div>
 <div class="noteTools"><div role="group" aria-label="Consultar"><button type="button" id="readNotes">Observaciones</button><button type="button" id="findPerson">Buscar streamer</button></div>
 <label><span id="lookupLabel"></span><input type="search" name="lookup" autocomplete="off"></label></div>
 <div id="noteList"></div></article>`;
 const box=view.querySelector('[name=lookup]'),list=el('noteList');
 let pages;
 function load(write){

  el('readNotes').setAttribute('aria-pressed',String(!write));
  el('findPerson').setAttribute('aria-pressed',String(write));
  el('lookupLabel').textContent=write?'Buscar por nombre o ID':'Buscar por nombre, ID o comentario';
  box.placeholder=write?'Nombre o ID':'Nombre, ID o comentario';
  releaseRows(list);
  list.innerHTML=`<div id="noteCount" role="status"></div><div id="feed"></div>`;
  pages=pager('feed',write?'search':'notes',p=>{
   el('noteCount').textContent=write?'Selecciona una cuenta para escribir · '+num(p.total):'Más recientes primero · '+num(p.total);
   if(!p.items.length)return `<p class="noteEmpty">${box.value.trim()?'Sin coincidencias. Prueba otro nombre o ID.':write?'No hay cuentas en esta selección.':'Aún no hay observaciones. Selecciona «Nueva observación» para registrar la primera.'}</p>`;
   return p.items.map(n=>{
    const r=remember(n);
    return `<section class="noteEntry"><div class="notePerson"><span class="noteInitial" aria-hidden="true">${esc(Array.from(title(r))[0].toUpperCase())}</span>
    <div>${display(r)}<small>${esc(r.APP)} · Tutora ${esc(r.TEAM)}</small></div>
    <button type="button" data-id="${r.index}" data-write aria-label="Escribir observación para ${esc(title(r))}">Escribir</button></div>
    ${write?'':`<p>${esc(n.BODY)}</p><small>Por ${esc(n.AUTHOR)} · ${new Date(n.CREATED).toLocaleString('es-CO',{dateStyle:'medium',timeStyle:'short',timeZone:'America/Bogota'})}</small>`}</section>`;
   }).join('');
  },{q:box.value.trim()},15);
 }
 el('addNote').onclick=()=>{box.value='';load(true);box.focus()};
 el('readNotes').onclick=()=>load(false);
 el('findPerson').onclick=()=>{load(true);box.focus()};
 box.oninput=delaySearch(q=>{if(q===box.value.trim())pages.reset({q})});
 load(false);
}
function profilePages(r,close){
 const params={app:r.APP,id:r.SID,team:r.TEAM||'',close:close||r.W||week};
 const linked=el('linkedApps');
 const pages=pager('accountHistory','profile',p=>{
  const hint=el('accountHint');
  if(hint)hint.textContent=p.linked?.length>1?'':'Sin otras cuentas vinculadas visibles.';
  if(linked&&!linked.children.length&&p.linked?.length>1){
   linked.innerHTML=`<h3>Cuentas vinculadas · ${p.linked.length}</h3><div class="accountTabs">${p.linked.map((x,i)=>`<button type="button" data-account="${i}" aria-pressed="${x.APP===r.APP&&x.SID===r.SID}"><b>${esc(x.APP)}</b> · ${esc(title(x))}<small>ID ${esc(x.SID)} · ${dateLabel(x.W)} · ${x.PAID?'Cobró':'Sin cobro confirmado'}</small><span>${value(x)==null?'Sin importe':num(value(x))+' '+unit(x)}</span></button>`).join('')}</div>`;
   linked.querySelectorAll('button').forEach(btn=>btn.onclick=()=>{
    const account=p.linked[btn.dataset.account];
    if(account.APP===r.APP&&account.SID===r.SID)return;
    openRow(remember(account),params.close);
   });
  }
  const history=p.chart.map(([W,PAID,v])=>({W,PAID,APP:r.APP,USD:v,PRODUCTION:v}));
  el('accountChart').innerHTML=(p.continuity?`<p class="returnSummary"><b>${p.continuity.weeks} semanas seguidas con cobro · ${esc(r.APP)}</b><br>Entre ${p.continuity.ids} ID al ${dateLabel(p.continuity.through)}. El gráfico y los importes corresponden solo al ID ${esc(r.SID)}.</p>`:'')+historyChart(history);
  if(r.TEAM){
   el('commentCount').textContent=p.commentCount;
   const comments=el('comments');
   comments.innerHTML=p.comments.map(n=>(p.continuity?'<small>ID '+esc(n.SID)+'</small>':'')+note(n)).join('')+footer({page:notePage,total:p.commentCount,pages:Math.ceil(p.commentCount/15),size:15});
   comments.querySelector('label')?.remove();
   comments.querySelectorAll('[data-page]').forEach(btn=>btn.onclick=()=>{notePage=Number(btn.dataset.page);pages.reset({notePage})});
  }
  return table(['Cierre','Cobro',unit(r)==='monedas'?'Monedas':'Resultado USD','Pago streamer','Comisión tutora'],p.items.map(x=>[dateLabel(x.W),x.PAID?'Sí':x.PRODUCTION==null?'Sin actividad reportada':x.APP==='SUPERLIVE'&&x.USD==null?'Por confirmar':'No',num(value(x)),payment(x),commission(x,x.APP)]));
 },params,10);
 let notePage=1;
}

function bindLinks(r){
 if(!data.admin)return;
 const container=el('connections'),picker=el('pairAccount');
 let serial=0;
 async function update(q){
  const token=++serial;
  picker.innerHTML='<option value="">Buscando cuentas…</option>';
  picker.onchange();
  try{
   const phone=cleanPhone(r);
   const result=await api('vinculos?'+new URLSearchParams({app:r.APP,id:r.SID,phone,q,same:el('linkMode').value==='same'}));
   if(!result||token!==serial||!container.isConnected)return;
   el('linked').innerHTML=result.linked.map(x=>'<p>'+esc(describe(x))+'</p>').join('');
   picker.innerHTML='<option value="">'+(result.choices.length?'Selecciona la cuenta':'Sin coincidencias. Busca por nombre o ID')+'</option>'+
     result.choices.map(x=>`<option value="${remember(x).index}">${phone.length>=9&&cleanPhone(x)===phone?'Mismo teléfono · ':''}${esc(describe(x))}</option>`).join('');
  }catch{picker.innerHTML='<option value="">No se pudo consultar. Reintenta la búsqueda.</option>'}
 }
 picker.onchange=()=>{
  picker.form.querySelector('[type=checkbox]').checked=false;
  picker.form.querySelector('[role=alert]').hidden=true;
  el('pairPreview').textContent=picker.value?describe(r)+' ↔ '+describe(data.rows[picker.value]):'';
 };
 const search=el('findAccount'),mode=el('linkMode');
 mode.onchange=()=>{
  const same=mode.value==='same';
  el('linkSearch').textContent=same?'Buscar otro ID en '+r.APP:'Buscar en otra aplicación';
  el('linkHint').textContent=same?'Selecciona el ID anterior o el nuevo. Se unifica la constancia en todos los cierres. Cada ID conserva sus pagos y comisiones. Si ambos cobraron en el mismo cierre, se bloqueará el vínculo.':'El teléfono solo sugiere coincidencias. Verifica la identidad antes de vincular.';
  picker.form.querySelector('.primary').textContent=same?'Confirmar reintegro':'Vincular cuentas';
  update(search.value.trim());
 };
 search.oninput=delaySearch(update);
 container.ontoggle=()=>{if(container.open)update(el('findAccount').value)};
}
