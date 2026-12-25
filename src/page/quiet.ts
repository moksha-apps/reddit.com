const POSTS = "shreddit-post, shreddit-ad-post";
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

/** The ring of a post once it turns, or nothing while the post is still being put together. */
function ringOf(post: Element) {
  const button = post.shadowRoot?.querySelector("shreddit-post-share-button");
  const ring = button?.shadowRoot?.querySelector("faceplate-progress");
  return ring?.shadowRoot?.getAnimations().length ? ring : null;
}

/**
 * Reddit starts the loading ring in every post's share button as soon as the post is there, although the ring stays
 * hidden until the button is used. A list of posts then keeps the page drawing for nothing. This pauses each ring
 * while it is hidden. The animation is started by a script, so no style rule can stop it.
 *
 * A post builds its button inside itself, which no observer of the document sees. So a post that is not ready is
 * looked at again a few times.
 */
export function quiet(document: Document) {
  const tries = new WeakMap<Element, number>();
  let timer: ReturnType<typeof setTimeout> | undefined;
  return function look() {
    clearTimeout(timer);
    timer = undefined;
    let again = false;
    for (const post of document.querySelectorAll(POSTS)) {
      const tried = tries.get(post) ?? 0;
      if (tried >= TRIES) continue;
      const ring = ringOf(post);
      if (ring) {
        tries.set(post, TRIES);
        watch.observe(ring, { attributes: true, attributeFilter: ["class"] });
        rest(ring);
      } else {
        tries.set(post, tried + 1);
        again = true;
      }
    }
    if (again) timer = setTimeout(look, WAIT);
  };
}
