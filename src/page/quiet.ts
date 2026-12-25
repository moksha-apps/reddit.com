const POSTS = "shreddit-post, shreddit-ad-post";
const done = new WeakSet<Element>();

/**
 * Reddit starts the loading ring in every post's share button as soon as the post is there, although the ring stays
 * hidden until the button is used. A list of posts then keeps the page drawing for nothing. This pauses each hidden
 * ring once. The animation is started by a script, so no style rule can stop it.
 */
export function quiet(document: Document) {
  for (const post of document.querySelectorAll(POSTS)) {
    if (done.has(post)) continue;
    const button = post.shadowRoot?.querySelector("shreddit-post-share-button");
    const ring = button?.shadowRoot?.querySelector("faceplate-progress");
    const turning = ring?.shadowRoot?.getAnimations() ?? [];
    if (!turning.length || !ring!.classList.contains("hidden")) continue;
    for (const one of turning) one.pause();
    done.add(post);
  }
}
