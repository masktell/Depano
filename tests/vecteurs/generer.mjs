// Produit seance.json avec OpenSSL, indépendamment des bibliothèques testées : node tests/vecteurs/generer.mjs
import crypto from "node:crypto";
import { writeFileSync } from "node:fs";

const motDePasse = "Clé d'été à Noël";
const sel = Buffer.from("000102030405060708090a0b0c0d0e0f", "hex");
const code = "482915";
const cle = crypto.argon2Sync("argon2id", {
  message: Buffer.from(motDePasse.normalize("NFC"), "utf8"),
  nonce: sel, parallelism: 4, tagLength: 32, memory: 64 * 1024, passes: 3,
});
const secret = crypto.createHmac("sha256", cle).update(`depano-v1|${code}`).digest("hex");

const cleCommune = Buffer.alloc(384, 0xa7);
cleCommune.fill(0, 0, 2);
function chiffrer(info, clairs, commune = cleCommune) {
  const k = Buffer.from(crypto.hkdfSync("sha256", commune, Buffer.alloc(0), info, 32));
  return clairs.map((clair, i) => {
    const nonce = Buffer.alloc(12);
    nonce.writeBigUInt64BE(BigInt(i), 4);
    const c = crypto.createCipheriv("aes-256-gcm", k, nonce).setAAD(Buffer.from("depano-v1"));
    return Buffer.concat([c.update(clair, "utf8"), c.final(), c.getAuthTag()]).toString("base64");
  });
}
const aleaPc = Buffer.alloc(32, 0x11);
const aleaAidant = Buffer.alloc(32, 0x22);
const clairs = ["Bonjour à tous", "", "Été à 10 €"];

const cleRenouvelee = Buffer.from(
  crypto.hkdfSync("sha256", cleCommune, Buffer.concat([aleaPc, aleaAidant]), "depano-v1 reprise", 32));

writeFileSync(new URL("seance.json", import.meta.url), JSON.stringify({
  motDePasse, sel: sel.toString("base64"), cle: cle.toString("base64"), code, secret,
  canal: {
    cleCommune: cleCommune.toString("base64"), clairs,
    pcVersAidant: chiffrer("depano-v1 pc>aidant", clairs),
    aidantVersPc: chiffrer("depano-v1 aidant>pc", clairs),
    aleaPc: aleaPc.toString("base64"), aleaAidant: aleaAidant.toString("base64"),
    renouvelePcVersAidant: chiffrer("depano-v1 pc>aidant", clairs, cleRenouvelee),
  },
}, null, 2) + "\n");
