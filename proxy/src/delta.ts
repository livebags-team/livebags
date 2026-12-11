/** Balance changes of one wallet in a jsonParsed getTransaction result. */
const WSOL = "So11111111111111111111111111111111111111112";

type TokenBal = { owner?: string; mint: string; uiTokenAmount: { amount: string; decimals: number } };

function sumFor(list: TokenBal[] | undefined, owner: string, mint: string): { raw: bigint; decimals: number | null } {
  let raw = 0n;
  let decimals: number | null = null;
  for (const b of list ?? []) {
    if (b.owner === owner && b.mint === mint) {
      raw += BigInt(b.uiTokenAmount.amount);
      decimals = b.uiTokenAmount.decimals;
    }
  }
  return { raw, decimals };
}

export function txDelta(tx: any, owner: string, mint: string) {
  const meta = tx?.meta ?? {};
  const pre = sumFor(meta.preTokenBalances, owner, mint);
  const post = sumFor(meta.postTokenBalances, owner, mint);
  const keys: string[] = (tx?.transaction?.message?.accountKeys ?? []).map((k: any) => (typeof k === "string" ? k : k.pubkey));
  const idx = keys.indexOf(owner);
  const lamports = idx >= 0 ? BigInt(meta.postBalances?.[idx] ?? 0) - BigInt(meta.preBalances?.[idx] ?? 0) : 0n;
  const wsol = mint === WSOL ? 0n : sumFor(meta.postTokenBalances, owner, WSOL).raw - sumFor(meta.preTokenBalances, owner, WSOL).raw;
  return {
    failed: meta.err != null,
    tokenDeltaRaw: (post.raw - pre.raw).toString(),
    decimals: post.decimals ?? pre.decimals,
    solDeltaLamports: (lamports + wsol).toString(),
    feeLamports: String(meta.fee ?? 0),
  };
}
