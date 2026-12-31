"use strict";

// Everything here runs from disk. The static content remains readable without JS.
function arrowKeys(container, change) {
  container.addEventListener("keydown", event => {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    event.preventDefault();
    change(event.key === "ArrowRight" ? 1 : -1);
  });
}

function initCover(stage) {
  const views = [["focus", "专注计时"], ["habits", "习惯清单"], ["stats", "一周回顾"]];
  const caption = stage.querySelector(".frame-index");
  const controls = stage.querySelector(".arrows");
  let index = 0;
  function step(delta) {
    index = (index + delta + views.length) % views.length;
    const [file, title] = views[index];
    for (const [selector, platform] of [[".monitor", "Windows"], [".handset", "Android"]]) {
      const img = stage.querySelector(selector + " img");
      img.src = `assets/screens/${platform.toLowerCase()}-${file}.png`;
      img.alt = `Potato ${platform} 版 · ${title}`;
    }
    caption.textContent = `0${index + 1} / 0${views.length}　${title}`;
  }
  for (const button of controls.querySelectorAll("button")) {
    button.addEventListener("click", () => step(Number(button.dataset.move)));
  }
  arrowKeys(controls, step);
  controls.hidden = false;
}

function initGallery(figure) {
  const controls = figure.querySelector(".switches");
  const shots = Array.from(figure.querySelectorAll("[data-caption]"));
  const buttons = shots.map((shot, i) => {
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = shot.dataset.caption;
    button.addEventListener("click", () => select(i));
    controls.append(button);
    return button;
  });
  let index = 0;
  function select(next) {
    index = (next + shots.length) % shots.length;
    shots.forEach((shot, i) => {
      shot.hidden = i !== index;
      buttons[i].setAttribute("aria-pressed", String(i === index));
    });
  }
  select(0);
  arrowKeys(controls, delta => {
    select(buttons.indexOf(document.activeElement) + delta);
    buttons[index].focus();
  });
  controls.hidden = false;
}

function initDemo(demo) {
  const counts = demo.querySelectorAll("[data-count]");
  const message = demo.querySelector(".equation");
  const merge = demo.querySelector("[data-merge]");
  const adds = demo.querySelectorAll("[data-add]");
  let common, added;
  function render(status) {
    counts.forEach((counter, i) => { counter.textContent = common + added[i]; });
    message.textContent = status ||
      `上次 ${common} 杯 ＋ 手机 ${added[0]} 杯 ＋ 电脑 ${added[1]} 杯 ＝ ${common + added[0] + added[1]} 杯`;
    merge.firstChild.textContent = added[0] + added[1] ? "模拟同步 " : "再次同步 ";
  }
  function reset() {
    common = 2;
    added = [1, 1];
    render();
  }
  adds.forEach((button, i) => {
    button.addEventListener("click", () => {
      added[i]++;
      render();
    });
    button.hidden = false;
  });
  merge.addEventListener("click", () => {
    const total = added[0] + added[1];
    common += total;
    added = [0, 0];
    render(total ? `合并了 ${total} 次打卡，两端现在都是 ${common} 杯。` :
      `没有新打卡，重复同步后仍是 ${common} 杯。`);
  });
  demo.querySelector("[data-reset]").addEventListener("click", reset);
  demo.querySelector(".actions").hidden = false;
  reset();
}

document.querySelectorAll("[data-stage]").forEach(initCover);
document.querySelectorAll("[data-gallery]").forEach(initGallery);
document.querySelectorAll("[data-demo]").forEach(initDemo);
