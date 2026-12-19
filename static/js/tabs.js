// Tabbed code blocks: show the tab bar and one panel at a time. Without this
// script every panel shows, one after another.
for (const tabs of document.querySelectorAll('.c-tabs')) {
  const buttons = [...tabs.querySelectorAll('.c-tabs__tab')];
  const panels = [...tabs.querySelectorAll('.c-tabs__panel')];
  const select = (i) => {
    buttons.forEach((b, k) => { b.classList.toggle('is-active', k === i); b.setAttribute('aria-selected', k === i); });
    panels.forEach((p, k) => { p.hidden = k !== i; });
  };
  buttons.forEach((b, i) => b.addEventListener('click', () => select(i)));
  tabs.querySelector('.c-tabs__bar').hidden = false;
  select(0);
}
