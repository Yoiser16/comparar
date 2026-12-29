window.addEventListener('pageshow',e=>{if(e.persisted)location.reload()});
(() => {
    if (!window.isSecureContext || !('serviceWorker' in navigator)) return;
    navigator.serviceWorker.register('/sw.js', {scope: '/', updateViaCache: 'none'})
        .catch(error => console.error('Registro de Imperium', error));
    if (matchMedia('(display-mode: standalone)').matches || navigator.standalone) return;

    const section = document.createElement('div');
    section.style.cssText = 'text-align:center;padding:12px;width:100%;box-sizing:border-box;flex:none';
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = 'Instalar Imperium';
    button.style.cssText = 'font:600 14px system-ui;color:#72152b;background:#fffaf1;border:1px solid #c7994a;border-radius:10px;padding:11px 20px;cursor:pointer';
    section.append(button);
    function show() {
        const footer = document.querySelector('footer');
        (footer || document.body).append(section);
    }
    window.addEventListener('beforeinstallprompt', event => {
        event.preventDefault();
        button.onclick = async () => {
            section.remove();
            await event.prompt();
        };
        show();
    });
    window.addEventListener('appinstalled', () => section.remove());
    if (/iPhone|iPad|iPod/.test(navigator.userAgent) ||
        (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)) {
        const help = document.createElement('p');
        help.textContent = 'En Safari, abre Compartir, elige Agregar a inicio y confirma con Agregar.';
        help.style.cssText = 'background:#fffaf1;color:#481424;padding:12px;border-radius:10px;font:15px/1.5 system-ui';
        help.hidden = true;
        section.append(help);
        button.onclick = () => { help.hidden = !help.hidden; };
        show();
    }
})();
