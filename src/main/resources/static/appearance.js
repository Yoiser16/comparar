(() => {
    const root = document.documentElement;
    const system = matchMedia('(prefers-color-scheme: dark)');
    const color = document.querySelector('meta[name="theme-color"]');
    const original = color?.content;
    const modes = {system:'Sistema', light:'Claro', dark:'Oscuro'};
    function read() {
        try { return localStorage.getItem('theme'); } catch { return null; }
    }
    function apply(value) {
        const mode = Object.hasOwn(modes, value) ? value : 'system';
        const dark = mode === 'system' ? system.matches : mode === 'dark';
        root.classList.toggle('dark', dark);
        root.dataset.appearance = mode;
        if (color) color.content = dark ? '#121113' : original;
        document.querySelectorAll('imperium-theme').forEach(host => host.updateMode?.(mode));
    }
    apply(read());
    system.addEventListener('change', () => apply(root.dataset.appearance));
    addEventListener('storage', e => {
        if (e.key === 'theme' || e.key === null) apply(read());
    });
    document.addEventListener('DOMContentLoaded', () => {
        const icons = {
            light:'M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0',
            dark:'M21 14A9.5 9.5 0 0 1 10 3a9.5 9.5 0 1 0 11 11Z',
            system:'M3 4h18v13H3ZM12 17v4M8 21h8'
        };
        for (const host of document.querySelectorAll('imperium-theme')) {
            const icon = key => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${icons[key]}"/></svg>`;
            const shadow = host.attachShadow({mode:'open'});
            shadow.innerHTML = `<style>
              button {display:grid;place-items:center;cursor:pointer;border:0;background:none;color:inherit;padding:0;border-radius:9px;width:100%;height:100%}
              button:focus-visible {outline:2px solid #c59044;outline-offset:2px}
              svg {width:20px;height:20px;stroke:currentColor;stroke-width:1.7;stroke-linejoin:round;stroke-linecap:round;fill:none}
              #choices {position:fixed;inset:auto;margin:0;padding:5px;gap:4px;border-radius:15px;box-shadow:0 8px 28px #21091230;
                background:var(--surface,#fffaf2);border:1px solid var(--edge,#dccfbd);color:var(--gold,#875b1c);z-index:9999}
              #choices:not([hidden]) {display:flex}
              #choices button {width:44px;height:44px}
              #choices button:hover {background:#c5904426}
              #choices button[aria-pressed=true] {background:#941932;color:white;box-shadow:inset 0 0 0 1px #d9b66f}
            </style>
            <button type="button" aria-controls="choices" aria-expanded="false"></button>
            <div id="choices" hidden role="group" aria-label="Apariencia">
              ${Object.entries(modes).map(([key,label])=>`<button type="button" data-mode="${key}" aria-label="${label}">${icon(key)}</button>`).join('')}
            </div>`;
            const trigger = shadow.querySelector('button');
            const menu = shadow.getElementById('choices');
            const buttons = [...menu.children];
            const topLayer = typeof menu.showPopover === 'function';
            if (topLayer) menu.popover = 'manual';
            host.updateMode = mode => {
                trigger.innerHTML = icon(mode);
                trigger.setAttribute('aria-label', 'Apariencia, ' + modes[mode]);
                buttons.forEach(btn => btn.setAttribute('aria-pressed',String(btn.dataset.mode === mode)));
            };
            host.updateMode(root.dataset.appearance);
            function close(restore = false) {
                if (menu.hidden) return;
                if (topLayer) menu.hidePopover();
                menu.hidden = true;
                trigger.setAttribute('aria-expanded','false');
                if (restore) trigger.focus({preventScroll:true});
            }
            trigger.onclick = () => {
                if (!menu.hidden) return close();
                menu.hidden = false;
                if (topLayer) menu.showPopover();
                trigger.setAttribute('aria-expanded','true');
                const rect = trigger.getBoundingClientRect();
                menu.style.left = Math.max(8,Math.min(innerWidth-menu.offsetWidth-8,rect.right-menu.offsetWidth))+'px';
                menu.style.top = (rect.bottom+menu.offsetHeight+12<innerHeight ? rect.bottom+7 : rect.top-menu.offsetHeight-7)+'px';
                menu.querySelector('[aria-pressed=true]').focus({preventScroll:true});
            };
            buttons.forEach(btn => btn.onclick = () => {
                apply(btn.dataset.mode);
                try { localStorage.setItem('theme',btn.dataset.mode); } catch { /* Private browsing */ }
                close(true);
            });
            shadow.addEventListener('keydown', e => {
                if (menu.hidden) return;
                if (e.key === 'Escape') {e.preventDefault();close(true);return;}
                const step = {ArrowRight:1,ArrowDown:1,ArrowLeft:-1,ArrowUp:-1}[e.key];
                if (!step) return;
                e.preventDefault();
                buttons[(buttons.indexOf(e.target)+step+buttons.length)%buttons.length].focus();
            });
            const outside = e => {if (!e.composedPath().includes(host)) close()};
            document.addEventListener('pointerdown',outside);
            document.addEventListener('focusin',outside);
            window.addEventListener('resize',()=>close());
            document.addEventListener('scroll',()=>close(),true);
        }
    });
})();
