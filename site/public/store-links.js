// LiveBags store links: the one place to paste them.
//
// When LiveBags is listed, paste each link between the quotes and push.
// While a link is "", its badge on livebags.fun shows "Coming soon" and goes nowhere.
//
//   dappStore  : the big main button (Solana dApp Store, where Seeker users install apps).
//                The dApp Store's own link format is
//                "solanadappstore://details?id=com.castlemints.livebags"
//                (opens the listing on a Seeker). An https:// web link also works.
//   googlePlay : e.g. "https://play.google.com/store/apps/details?id=com.castlemints.livebags"
//   appStore   : the App Store badge stays hidden until you put a link here.
window.LIVEBAGS_STORE_LINKS = {
  dappStore: "",
  googlePlay: "",
  appStore: ""
};
