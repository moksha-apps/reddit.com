const POSTS = "shreddit-post, shreddit-ad-post";
const RING = "faceplate-progress";
const BUTTON = "shreddit-post-share-button";
const SOON = 200;
const WAIT = 1_500;
const TRIES = 4;

/** What this module paused, so that only that goes on again. */
const paused = new WeakMap<Element, Animation[]>();
const watch = new MutationObserver(changes => { for (const change of changes) rest(change.target as Element); });

function rest(ring: Element) {
  if (ring.classList.contains("hidden")) {
    const turning = ring.shadowRoot?.getAnimations().filter(one => one.playState === "running") ?? [];
    if (!turning.length) return;
    for (const one of turning) one.pause();
    paused.set(ring, turning);
  } else {
    for (const one of paused.get(ring) ?? []) one.play();
    paused.delete(ring);
  }
}

/**
 * Waits until the post has built its ring, and then keeps the ring at rest while it is hidden. A post builds its button
 * inside itself, and the button builds its ring the same way, so each of them is watched until the next one is there.
 */
function follow(post: Element) {
  let tries = TRIES;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const building = new MutationObserver(() => check(SOON));
  const check = (after: number) => { timer ??= setTimeout(step, after); };
  /** For what no observer reports. */
  const retry = () => { if (tries-- > 0) check(WAIT); };

  function step() {
    timer = undefined;
    let at = post;
    for (const next of [BUTTON, RING, ""]) {
      const inside = at.shadowRoot;
      if (!inside) {
        if (customElements.get(at.localName)) retry();
        else void customElements.whenDefined(at.localName).then(() => check(SOON));
        return;
      }
      building.observe(inside, { childList: true, subtree: true });
      if (!next) break;
      const found = inside.querySelector(next);
      if (!found) return;
      at = found;
    }
    if (!at.shadowRoot!.getAnimations().length) return retry();
    building.disconnect();
    watch.observe(at, { attributes: true, attributeFilter: ["class"] });
    rest(at);
  }
  step();
}

/**
 * Reddit starts the loading ring in every post's share button as soon as the post is there, although the ring stays
 * hidden until the button is used. A list of posts then keeps the page drawing for nothing. This pauses each ring
 * while it is hidden. The animation is started by a script, so no style rule can stop it.
 */
export function quiet(document: Document) {
  const known = new WeakSet<Element>();
  return function look() {
    for (const post of document.querySelectorAll(POSTS)) {
      if (known.has(post)) continue;
      known.add(post);
      follow(post);
    }
  };
}
