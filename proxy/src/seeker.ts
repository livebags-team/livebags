/**
 * Seeker Genesis Token (SGT) check, ported from Solana Mobile's @solana-mobile/skr-genesis-token:
 * a wallet is a verified Seeker owner when it holds a Token-2022 mint whose TokenGroupMember
 * extension points at the SGT group and whose MetadataPointer points at the same address.
 */
export const SGT_GROUP_ADDRESS = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te";
export const TOKEN_2022_PROGRAM_ADDRESS = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb";

const ACCOUNT_TYPE_OFFSET = 165;
const ACCOUNT_TYPE_MINT = 1;
const EXTENSIONS_OFFSET = 166;
const EXT_METADATA_POINTER = 18;
const EXT_TOKEN_GROUP_MEMBER = 23;
const METADATA_POINTER_LENGTH = 64;
const TOKEN_GROUP_MEMBER_LENGTH = 72;

const ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

export function base58Encode(bytes: Uint8Array): string {
  const digits: number[] = [0];
  for (const byte of bytes) {
    let carry = byte;
    for (let i = 0; i < digits.length; i++) {
      carry += digits[i] << 8;
      digits[i] = carry % 58;
      carry = Math.floor(carry / 58);
    }
    while (carry > 0) {
      digits.push(carry % 58);
      carry = Math.floor(carry / 58);
    }
  }
  let out = "";
  for (const b of bytes) {
    if (b !== 0) break;
    out += "1";
  }
  for (let i = digits.length - 1; i >= 0; i--) out += ALPHABET[digits[i]];
  // A run of leading zero bytes yields one "1" each; drop the extra zero digit for all-zero input.
  return bytes.every((b) => b === 0) ? "1".repeat(bytes.length) : out;
}

export function decodeSgtMint(data: Uint8Array): { memberNumber: bigint } | null {
  if (data.length < EXTENSIONS_OFFSET || data[ACCOUNT_TYPE_OFFSET] !== ACCOUNT_TYPE_MINT) return null;
  const view = new DataView(data.buffer, data.byteOffset, data.byteLength);
  let group: string | undefined;
  let metadata: string | undefined;
  let memberNumber: bigint | undefined;
  let offset = EXTENSIONS_OFFSET;
  while (offset + 4 <= data.length) {
    const type = view.getUint16(offset, true);
    const length = view.getUint16(offset + 2, true);
    const start = offset + 4;
    const end = start + length;
    if (type === 0 || end > data.length) break;
    if (type === EXT_METADATA_POINTER && length === METADATA_POINTER_LENGTH) {
      metadata = base58Encode(data.subarray(start + 32, start + 64));
    } else if (type === EXT_TOKEN_GROUP_MEMBER && length === TOKEN_GROUP_MEMBER_LENGTH) {
      group = base58Encode(data.subarray(start + 32, start + 64));
      memberNumber = view.getBigUint64(start + 64, true);
    }
    offset = end;
  }
  if (group !== SGT_GROUP_ADDRESS || metadata !== SGT_GROUP_ADDRESS || memberNumber === undefined) return null;
  return { memberNumber };
}

type RpcCall = (method: string, params: unknown[]) => Promise<any>;

/** Returns the lowest-numbered SGT the owner holds, or null. */
export async function findSeekerGenesisToken(rpc: RpcCall, owner: string): Promise<{ mint: string; memberNumber: number } | null> {
  const accounts = await rpc("getTokenAccountsByOwner", [
    owner,
    { programId: TOKEN_2022_PROGRAM_ADDRESS },
    { commitment: "confirmed", encoding: "jsonParsed" },
  ]);
  const mints = new Set<string>();
  for (const a of accounts?.value ?? []) {
    const info = a?.account?.data?.parsed?.info;
    if (info?.mint && info?.tokenAmount?.amount !== "0") mints.add(info.mint);
  }
  const held = [...mints];
  let best: { mint: string; memberNumber: number } | null = null;
  for (let i = 0; i < held.length; i += 100) {
    const batch = held.slice(i, i + 100);
    const res = await rpc("getMultipleAccounts", [batch, { commitment: "confirmed", encoding: "base64" }]);
    (res?.value ?? []).forEach((acct: any, idx: number) => {
      if (!acct || acct.owner !== TOKEN_2022_PROGRAM_ADDRESS) return;
      const decoded = decodeSgtMint(Uint8Array.from(Buffer.from(acct.data[0], "base64")));
      if (decoded && (!best || Number(decoded.memberNumber) < best.memberNumber)) {
        best = { mint: batch[idx], memberNumber: Number(decoded.memberNumber) };
      }
    });
  }
  return best;
}
