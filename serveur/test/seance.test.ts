import { env } from "cloudflare:workers";
import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { afterEach, expect, test, vi } from "vitest";
import { demander, nouvelleIp, ouvrirAidant, ouvrirPaire, ouvrirPc, ouvrirSecourable, ouvrirVerifiee, revenir, secourir } from "./aide";

afterEach(() => { vi.useRealTimers(); });

/** Un téléphone relié depuis une minute, sans signe de vie depuis. */
async function ouvrirTelephoneMuet() {
  const { pc, code } = await ouvrirPc();
  vi.useFakeTimers({ toFake: ["Date"], now: Date.now() - 60_000 });
  const aidant = await ouvrirAidant(code);
  vi.useRealTimers();
  await pc.suivant();
  return { pc, aidant, code };
}

const objet = (code: string) => env.SEANCES.get(env.SEANCES.idFromName(code));
const elementsStockes = (code: string) =>
  runInDurableObject(objet(code), async (_, etat) => (await etat.storage.list()).size);

test("pc_sans_cle", async () => {
  expect((await demander("/pc")).status).toBe(101);
});

test("code_attribue", async () => {
  const { code, duree } = await ouvrirPc();
  expect(code).toMatch(/^\d{6}$/);
  expect(duree).toBe(300);
});

test("codes_differents_pour_deux_pc", async () => {
  expect((await ouvrirPc()).code).not.toBe((await ouvrirPc()).code);
});

test("code_deja_reserve_refuse", async () => {
  const { code } = await ouvrirPc();
  expect(await objet(code).reserver()).toBe(false);
});

test("code_inconnu", async () => {
  expect((await demander("/aidant/000000")).status).toBe(404);
  expect((await demander("/aidant/12345")).status).toBe(404);
  expect((await demander("/")).status).toBe(404);
});

test("limite_par_adresse", async () => {
  const ip = nouvelleIp();
  for (let i = 0; i < 10; i++) expect((await demander("/aidant/000000", {}, ip)).status).toBe(404);
  expect((await demander("/aidant/000000", {}, ip)).status).toBe(429);
  expect((await demander("/pc", {}, ip)).status).toBe(429);
});

test("limite_par_reseau_ipv6", async () => {
  for (let i = 1; i <= 10; i++)
    expect((await demander("/aidant/000000", {}, `2001:db9:0:7::${i}`)).status).toBe(404);
  expect((await demander("/aidant/000000", {}, "2001:db9:0:7:a:b:c:d")).status).toBe(429);
  expect((await demander("/aidant/000000", {}, "2001:db9:0:8::1")).status).toBe(404);
});

test("taille_controlee_apres_reecriture", async () => {
  const { aidant } = await ouvrirPaire();
  aidant.ws.send(`{"t":"pair","m":{"x":[${Array(3200).fill("1e20").join()}]}}`);
  expect(await aidant.fermeture).toBe(4005);
});

test("messages_transmis", async () => {
  const { pc, code } = await ouvrirPc();
  const aidant = await ouvrirAidant(code);
  expect(await pc.suivant()).toEqual({ t: "arrivee" });
  pc.envoyer({ t: "pair", m: { e: "sel", sel: "é", reste: 3 } });
  expect(await aidant.suivant()).toEqual({ t: "pair", m: { e: "sel", sel: "é", reste: 3 } });
  aidant.envoyer({ t: "pair", m: { e: "tour1" } });
  expect(await pc.suivant()).toEqual({ t: "pair", m: { e: "tour1" } });
});

test("second_telephone", async () => {
  const { code } = await ouvrirPaire();
  expect((await demander(`/aidant/${code}`)).status).toBe(409);
});

test("telephone_muet_remplace", async () => {
  const { pc, aidant, code } = await ouvrirTelephoneMuet();
  const nouveau = await ouvrirAidant(code);
  expect(await pc.suivant()).toEqual({ t: "depart" });
  expect(await pc.suivant()).toEqual({ t: "arrivee" });
  expect(await aidant.fermeture).toBe(4003);
  pc.envoyer({ t: "pair", m: { e: "sel" } });
  expect(await nouveau.suivant()).toEqual({ t: "pair", m: { e: "sel" } });
});

test("telephone_qui_donne_signe_de_vie_conserve", async () => {
  const { pc, aidant, code } = await ouvrirTelephoneMuet();
  const reponse = new Promise((r) => aidant.ws.addEventListener("message", (e) => r(e.data), { once: true }));
  aidant.envoyer("ping");
  expect(await reponse).toBe("pong");
  expect((await demander(`/aidant/${code}`)).status).toBe(409);
  expect(await pc.silencieux()).toBe(true);
});

test("messages_ignores_apres_un_refus", async () => {
  const { pc, aidant } = await ouvrirPaire();
  aidant.envoyer("pas du json");
  aidant.envoyer({ t: "pair", m: { e: "tour1" } });
  expect(await pc.suivant()).toEqual({ t: "depart" });
  expect(await pc.silencieux()).toBe(true);
});

test("telephone_parti_avant_verification", async () => {
  const { pc, aidant, code } = await ouvrirPaire();
  aidant.ws.close(1000);
  expect(await pc.suivant()).toEqual({ t: "depart" });
  await ouvrirAidant(code);
  expect(await pc.suivant()).toEqual({ t: "arrivee" });
});

test("onzieme_arrivee", async () => {
  const { pc, code } = await ouvrirPc();
  for (let i = 0; i < 10; i++) {
    const aidant = await ouvrirAidant(code);
    await pc.suivant();
    aidant.ws.close(1000);
    await pc.suivant();
  }
  expect((await demander(`/aidant/${code}`)).status).toBe(404);
});

test("verifie_reserve_au_pc", async () => {
  const { pc, aidant } = await ouvrirPaire();
  aidant.envoyer({ t: "verifie" });
  expect(await aidant.fermeture).toBe(4005);
  expect(await pc.suivant()).toEqual({ t: "depart" });
});

test("verifie_sans_telephone", async () => {
  const { pc } = await ouvrirPc();
  pc.envoyer({ t: "verifie" });
  expect(await pc.fermeture).toBe(4005);
});

test("code_consomme", async () => {
  const { pc, aidant, code } = await ouvrirPaire();
  pc.envoyer({ t: "verifie" });
  await pc.suivant();
  await pc.suivant();
  aidant.ws.close(1000);
  await pc.suivant();
  expect((await demander(`/aidant/${code}`)).status).toBe(404);
});

test("expiration", async () => {
  const { pc, aidant, code } = await ouvrirPaire();
  expect(await runDurableObjectAlarm(objet(code))).toBe(true);
  expect(await pc.fermeture).toBe(4004);
  expect(await aidant.fermeture).toBe(4004);
  expect(await elementsStockes(code)).toBe(0);
  expect((await demander(`/aidant/${code}`)).status).toBe(404);
});

test("alarme_repoussee_apres_verification", async () => {
  const { pc, code } = await ouvrirPaire();
  const alarme = () => runInDurableObject(objet(code), (_, etat) => etat.storage.getAlarm());
  expect((await alarme())! - Date.now()).toBeLessThanOrEqual(5 * 60_000);
  pc.envoyer({ t: "verifie" });
  await pc.suivant();
  expect((await alarme())! - Date.now()).toBeGreaterThan(11 * 3_600_000);
});

test("pc_parti", async () => {
  const { pc, aidant, code } = await ouvrirPaire();
  pc.ws.close(1000);
  expect(await aidant.fermeture).toBe(4003);
  expect(await elementsStockes(code)).toBe(0);
});

test.each([
  ["illisible", "pas du json"],
  ["sans_type", "[]"],
  ["nul", "null"],
  ["type_inconnu", '{"t":"autre"}'],
  ["pair_sans_contenu", '{"t":"pair"}'],
  ["trop_long", JSON.stringify({ t: "pair", m: { d: "é".repeat(8 * 1024) } })],
])("message_refuse_%s", async (_, message) => {
  const { pc, aidant, code } = await ouvrirPaire();
  aidant.envoyer(message);
  expect(await aidant.fermeture).toBe(4005);
  expect(await pc.suivant()).toEqual({ t: "depart" });
  const autre = await ouvrirAidant(code);
  expect(await pc.suivant()).toEqual({ t: "arrivee" });
  pc.envoyer({ t: "pair", m: { e: "sel" } });
  expect(await autre.suivant()).toEqual({ t: "pair", m: { e: "sel" } });
});

test("relais_avant_verification", async () => {
  const { pc, aidant } = await ouvrirPaire();
  aidant.envoyer({ t: "relais" });
  expect(await aidant.fermeture).toBe(4005);
  expect(await pc.suivant()).toEqual({ t: "depart" });
  expect(await pc.silencieux()).toBe(true);
});

test("relais_apres_verification", async () => {
  const { pc, aidant } = await ouvrirPaire();
  const attendu = { t: "relais", iceServers: [{ urls: ["stun:stun.cloudflare.com:3478"] }], secours: expect.stringMatching(/^[0-9a-f]{64}$/) };
  pc.envoyer({ t: "verifie" });
  expect(await pc.suivant()).toEqual(attendu);
  expect(await aidant.suivant()).toEqual(attendu);
  await pc.suivant();
  await aidant.suivant();
  aidant.envoyer({ t: "relais" });
  expect(await pc.suivant()).toEqual(attendu);
  expect(await aidant.suivant()).toEqual(attendu);
});

const alarme = (code: string) => runInDurableObject(objet(code), (_, etat) => etat.storage.getAlarm());

test("billets_apres_verification", async () => {
  const { billets } = await ouvrirVerifiee();
  expect(billets.pc).toMatch(/^[0-9a-f]{64}$/);
  expect(billets.aidant).toMatch(/^[0-9a-f]{64}$/);
  expect(billets.pc).not.toBe(billets.aidant);
});

test("billets_gardes_sous_forme_d_empreintes", async () => {
  const { billets, code } = await ouvrirVerifiee();
  const stocke = await runInDurableObject(objet(code), async (_, etat) => JSON.stringify([...(await etat.storage.list())]));
  expect(stocke).not.toContain(billets.pc);
  expect(stocke).not.toContain(billets.aidant);
});

test.each(["aidant", "pc"] as const)("retour_%s", async (role) => {
  const seance = await ouvrirVerifiee();
  const autre = seance[role === "pc" ? "aidant" : "pc"];
  seance[role].ws.close(1000);
  expect(await autre.suivant()).toEqual({ t: "depart" });
  const revenu = await revenir(role, seance.code, seance.billets[role]);
  expect(await revenu.suivant()).toEqual({ t: "retour", n: 1 });
  expect(await autre.suivant()).toEqual({ t: "retour", n: 1 });
  revenu.envoyer({ t: "pair", m: { e: "r" } });
  expect(await autre.suivant()).toEqual({ t: "pair", m: { e: "r" } });
  autre.envoyer({ t: "pair", m: { e: "s" } });
  expect(await revenu.suivant()).toEqual({ t: "pair", m: { e: "s" } });
});

test("retour_des_deux", async () => {
  const { pc, aidant, code, billets } = await ouvrirVerifiee();
  aidant.ws.close(1000);
  await pc.suivant();
  pc.ws.close(1000);
  const nouvelAidant = await revenir("aidant", code, billets.aidant);
  expect(await nouvelAidant.silencieux()).toBe(true);
  const nouveauPc = await revenir("pc", code, billets.pc);
  expect(await nouveauPc.suivant()).toEqual({ t: "retour", n: 1 });
  expect(await nouvelAidant.suivant()).toEqual({ t: "retour", n: 1 });
});

test("billet_faux_absent_ou_de_l_autre_role", async () => {
  const { pc, aidant, code, billets } = await ouvrirVerifiee();
  for (const billet of ["0".repeat(64), "", billets.pc]) await expect(revenir("aidant", code, billet)).rejects.toThrow("404");
  await expect(revenir("pc", code, billets.aidant)).rejects.toThrow("404");
  expect((await demander(`/pc/${code}`, { Authorization: "Bearer cle-de-test" })).status).toBe(404);
  aidant.envoyer({ t: "pair", m: { e: "c" } });
  expect(await pc.suivant()).toEqual({ t: "pair", m: { e: "c" } });
});

test("billet_avant_verification", async () => {
  const { code } = await ouvrirPaire();
  await expect(revenir("aidant", code, "undefined")).rejects.toThrow("404");
});

test("ancienne_connexion_remplacee", async () => {
  const { pc, aidant, code, billets } = await ouvrirVerifiee();
  const revenu = await revenir("aidant", code, billets.aidant);
  expect(await aidant.fermeture).toBe(4003);
  expect(await pc.suivant()).toEqual({ t: "retour", n: 1 });
  expect(await revenu.suivant()).toEqual({ t: "retour", n: 1 });
  expect(await pc.silencieux()).toBe(true);
});

test("absence_de_90_secondes", async () => {
  const { pc, aidant, code, billets } = await ouvrirVerifiee();
  aidant.ws.close(1000);
  await pc.suivant();
  const reste = (await alarme(code))! - Date.now();
  expect(reste).toBeGreaterThan(80_000);
  expect(reste).toBeLessThanOrEqual(90_000);
  expect(await runDurableObjectAlarm(objet(code))).toBe(true);
  expect(await pc.fermeture).toBe(4003);
  expect(await elementsStockes(code)).toBe(0);
  await expect(revenir("aidant", code, billets.aidant)).rejects.toThrow("404");
});

test("duree_maximale_conservee", async () => {
  const { pc, aidant, code, billets } = await ouvrirVerifiee();
  const limite = await alarme(code);
  aidant.ws.close(1000);
  await pc.suivant();
  await revenir("aidant", code, billets.aidant);
  await pc.suivant();
  expect(await alarme(code)).toBe(limite);
});

test.each(["aidant", "pc"] as const)("fin_demandee_par_%s", async (role) => {
  const seance = await ouvrirVerifiee();
  seance[role].envoyer({ t: "fin" });
  expect(await seance[role === "pc" ? "aidant" : "pc"].fermeture).toBe(4003);
  expect(await elementsStockes(seance.code)).toBe(0);
  await expect(revenir(role, seance.code, seance.billets[role])).rejects.toThrow("404");
});

test("fin_avant_verification_refusee", async () => {
  const { pc, aidant } = await ouvrirPaire();
  aidant.envoyer({ t: "fin" });
  expect(await aidant.fermeture).toBe(4005);
  expect(await pc.suivant()).toEqual({ t: "depart" });
});

test("secours_transmis_dans_les_deux_sens", async () => {
  const { pc, aidant, code, jetons } = await ouvrirSecourable();
  const [a, b] = [await secourir("pc", code, jetons.pc), await secourir("aidant", code, jetons.aidant)];
  await pc.suivant();
  await aidant.suivant();
  a.ws.send(new Uint8Array([1, 2]));
  b.ws.send(new Uint8Array([3]));
  await vi.waitFor(() => expect([b.paquets, a.paquets]).toEqual([[[1, 2]], [[3]]]));
  expect(await pc.silencieux()).toBe(true);
  expect(await aidant.silencieux()).toBe(true);
});

test("secours_sans_jeton_valable", async () => {
  const { code, jetons } = await ouvrirSecourable();
  for (const jeton of ["", "undefined", "0".repeat(64), jetons.aidant]) await expect(secourir("pc", code, jeton)).rejects.toThrow("404");
  const autre = await ouvrirPaire();
  await expect(secourir("pc", autre.code, "undefined")).rejects.toThrow("404");
});

test("secours_jetons_gardes_sous_forme_d_empreintes", async () => {
  const { code, jetons } = await ouvrirSecourable();
  const stocke = await runInDurableObject(objet(code), async (_, etat) => JSON.stringify([...(await etat.storage.list())]));
  expect(stocke).not.toContain(jetons.pc);
  expect(stocke).not.toContain(jetons.aidant);
});

test("secours_perdu_puis_rouvert_sans_toucher_la_seance", async () => {
  const { pc, aidant, code, jetons } = await ouvrirSecourable();
  await pc.suivant();
  await aidant.suivant();
  const premiere = await secourir("pc", code, jetons.pc);
  const aidantSecouru = await secourir("aidant", code, jetons.aidant);
  const seconde = await secourir("pc", code, jetons.pc);
  expect(await premiere.fermeture).toBe(4003);
  aidantSecouru.ws.send(new Uint8Array([7]));
  await vi.waitFor(() => expect(seconde.paquets).toEqual([[7]]));
  seconde.ws.close(1000);
  expect(await aidant.silencieux()).toBe(true);
  expect(await alarme(code)).toBeGreaterThan(Date.now() + 3_600_000);
});

test("secours_message_refuse", async () => {
  const { code, jetons } = await ouvrirSecourable();
  const [a, b] = [await secourir("pc", code, jetons.pc), await secourir("aidant", code, jetons.aidant)];
  a.ws.send(new Uint8Array(64 * 1024 + 1));
  b.ws.send("texte");
  expect(await a.fermeture).toBe(4005);
  expect(await b.fermeture).toBe(4005);
});

test("secours_ferme_avec_la_seance", async () => {
  const { pc, code, jetons } = await ouvrirSecourable();
  const a = await secourir("aidant", code, jetons.aidant);
  pc.envoyer({ t: "fin" });
  expect(await a.fermeture).toBe(4003);
  await expect(secourir("aidant", code, jetons.aidant)).rejects.toThrow("404");
});

test("secours_compte_a_part_dans_la_limite", async () => {
  const ip = nouvelleIp();
  for (let i = 0; i < 10; i++) expect((await demander("/secours/pc/000000", {}, ip)).status).toBe(404);
  expect((await demander("/secours/pc/000000", {}, ip)).status).toBe(429);
  expect((await demander("/pc", {}, ip)).status).toBe(101);
});
