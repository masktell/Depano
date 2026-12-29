var __defProp = Object.defineProperty;
var __name = (target, value) => __defProp(target, "name", { value, configurable: true });

// src/seance.ts
import { DurableObject } from "cloudflare:workers";

// src/relais.ts
var DUREE_S = 2 * 60 * 60;
var SANS_RELAIS = [{ urls: ["stun:stun.cloudflare.com:3478"] }];
async function identifiantsRelais(env, chercher = fetch) {
  if (!env.TURN_KEY_ID || !env.TURN_KEY_API_TOKEN) return SANS_RELAIS;
  try {
    const reponse = await chercher(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${env.TURN_KEY_ID}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers: { Authorization: `Bearer ${env.TURN_KEY_API_TOKEN}`, "Content-Type": "application/json" },
        body: JSON.stringify({ ttl: DUREE_S }),
        signal: AbortSignal.timeout(5e3)
      }
    );
    if (!reponse.ok) throw new Error(`r\xE9ponse ${reponse.status}`);
    const { iceServers } = await reponse.json();
    if (!Array.isArray(iceServers)) throw new Error("r\xE9ponse inattendue");
    return iceServers;
  } catch (e) {
    console.error("Relais indisponible :", e instanceof Error ? e.message : e);
    return SANS_RELAIS;
  }
}
__name(identifiantsRelais, "identifiantsRelais");

// src/seance.ts
var DUREE_CODE_S = 5 * 60;
var DUREE_SEANCE_MS = 12 * 60 * 60 * 1e3;
var ARRIVEES_MAXIMUM = 10;
var TAILLE_MAXIMUM = 16 * 1024;
var ABSENCE_MAXIMUM_MS = 9e4;
var SILENCE_MAXIMUM_MS = 3e4;
var PAQUETS_MAXIMUM = 64 * 1024;
var AUTRE_PARTI = 4003;
var EXPIRE = 4004;
var REFUSE = 4005;
var Seance = class extends DurableObject {
  static {
    __name(this, "Seance");
  }
  constructor(ctx, env) {
    super(ctx, env);
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }
  /** Renvoie false si le code est déjà utilisé. */
  async reserver() {
    if (await this.lireEtat()) return false;
    await this.ctx.storage.put("etat", { arrivees: 0 });
    await this.ctx.storage.setAlarm(Date.now() + DUREE_CODE_S * 1e3);
    return true;
  }
  async fetch(request) {
    const chemin = new URL(request.url).pathname.split("/");
    const billet = request.headers.get("Depano-Billet");
    if (chemin[1] === "secours") return this.secourir(chemin[2], billet ?? "");
    const [, role, code] = chemin;
    if (billet !== null) return this.revenir(role, billet);
    return role === "pc" ? this.entrerPc(code) : this.entrerAidant();
  }
  async webSocketMessage(ws, message) {
    if (this.suivi(ws).parti) return;
    const destinataire = this.suivi(ws).secours;
    if (destinataire) {
      if (typeof message === "string" || message.byteLength > PAQUETS_MAXIMUM) ws.close(REFUSE, "Message refus\xE9");
      else for (const autre of this.secours(destinataire)) autre.send(message);
      return;
    }
    const role = this.role(ws);
    const m = lire(message);
    if (m?.t === "pair" && typeof m.m === "object" && m.m !== null) {
      const transmis = JSON.stringify({ t: "pair", m: m.m });
      if (tropLong(transmis)) await this.refuser(ws);
      else this.transmettre(role === "pc" ? "aidant" : "pc", transmis);
      return;
    }
    const etat = await this.lireEtat();
    if (!etat) return;
    if (m?.t === "verifie" && role === "pc" && !etat.verifiee && this.present("aidant")) {
      await this.consommer(etat);
    } else if (m?.t === "relais" && etat.verifiee) {
      await this.envoyerRelais();
    } else if (m?.t === "fin" && etat.verifiee) {
      await this.terminer(AUTRE_PARTI, "S\xE9ance termin\xE9e");
    } else {
      await this.refuser(ws);
    }
  }
  /** Le code ne sert plus : seuls les deux appareils vérifiés peuvent revenir, avec leur billet. */
  async consommer(etat) {
    const billets = { pc: tirerBillet(), aidant: tirerBillet() };
    const limite = Date.now() + DUREE_SEANCE_MS;
    await this.ctx.storage.put("etat", {
      ...etat,
      verifiee: { limite, retours: 0, billets: { pc: await empreinte(billets.pc), aidant: await empreinte(billets.aidant) } }
    });
    await this.ctx.storage.setAlarm(limite);
    await this.envoyerRelais();
    this.envoyer("pc", { t: "billet", b: billets.pc });
    this.envoyer("aidant", { t: "billet", b: billets.aidant });
  }
  /**
   * Transporte les paquets de deux appareils qui ne se joignent pas directement, par exemple à travers un VPN.
   * Ils restent chiffrés entre les deux appareils.
   */
  async secourir(role, jeton) {
    const recue = await empreinte(jeton);
    const etat = await this.lireEtat();
    if (etat?.verifiee?.jetons?.[role] !== recue) return new Response(null, { status: 404 });
    for (const ws of this.secours(role)) ws.close(AUTRE_PARTI, "Remplac\xE9");
    const { 0: client, 1: serveur } = new WebSocketPair();
    this.ctx.acceptWebSocket(serveur, [`secours-${role}`]);
    serveur.serializeAttachment({ entree: Date.now(), parti: false, secours: role === "pc" ? "aidant" : "pc" });
    return new Response(null, { status: 101, webSocket: client });
  }
  async revenir(role, billet) {
    const recue = await empreinte(billet);
    const etat = await this.lireEtat();
    if (etat?.verifiee?.billets[role] !== recue) return new Response(null, { status: 404 });
    for (const ws of this.ouverts(role)) {
      this.marquerParti(ws);
      ws.close(AUTRE_PARTI, "Remplac\xE9");
    }
    const complet = this.present(role === "pc" ? "aidant" : "pc");
    const n = etat.verifiee.retours + 1;
    if (complet) {
      await this.ctx.storage.put("etat", { ...etat, verifiee: { ...etat.verifiee, retours: n } });
      await this.ctx.storage.setAlarm(etat.verifiee.limite);
    }
    return this.accepter(role, () => {
      if (!complet) return;
      this.envoyer("pc", { t: "retour", n });
      this.envoyer("aidant", { t: "retour", n });
    });
  }
  async refuser(ws) {
    ws.close(REFUSE, "Message refus\xE9");
    await this.partir(ws);
  }
  async webSocketClose(ws) {
    await this.partir(ws);
  }
  async webSocketError(ws) {
    await this.partir(ws);
  }
  async alarm() {
    const limite = (await this.lireEtat())?.verifiee?.limite;
    if (limite && Date.now() < limite) await this.terminer(AUTRE_PARTI, "S\xE9ance abandonn\xE9e");
    else await this.terminer(EXPIRE, "Code expir\xE9");
  }
  async entrerPc(code) {
    if (!await this.lireEtat() || this.present("pc")) return new Response(null, { status: 409 });
    return this.accepter("pc", (ws) => ws.send(JSON.stringify({ t: "code", code, duree: DUREE_CODE_S })));
  }
  async entrerAidant() {
    const etat = await this.lireEtat();
    if (!etat || etat.verifiee || !this.present("pc")) return new Response(null, { status: 404 });
    await this.libererPlace();
    if (this.present("aidant")) return new Response(null, { status: 409 });
    if (etat.arrivees >= ARRIVEES_MAXIMUM) return new Response(null, { status: 404 });
    await this.ctx.storage.put("etat", { ...etat, arrivees: etat.arrivees + 1 });
    return this.accepter("aidant", () => this.envoyer("pc", { t: "arrivee" }));
  }
  /** Écarte un téléphone déjà parti ou muet : après une coupure, l'aidant peut revenir avec le même code. */
  async libererPlace() {
    for (const ws of this.ctx.getWebSockets("aidant")) {
      const signe = this.ctx.getWebSocketAutoResponseTimestamp(ws)?.getTime() ?? 0;
      const muet = Date.now() - Math.max(signe, this.suivi(ws).entree) > SILENCE_MAXIMUM_MS;
      if (ws.readyState === WebSocket.OPEN && !muet) continue;
      if (ws.readyState === WebSocket.OPEN) ws.close(AUTRE_PARTI, "Remplac\xE9");
      await this.partir(ws);
    }
  }
  accepter(role, ensuite) {
    const { 0: client, 1: serveur } = new WebSocketPair();
    this.ctx.acceptWebSocket(serveur, [role]);
    serveur.serializeAttachment({ entree: Date.now(), parti: false });
    ensuite(serveur);
    return new Response(null, { status: 101, webSocket: client });
  }
  /** Signale un départ une seule fois. Avant la vérification, le départ du PC termine tout. */
  async partir(ws) {
    if (this.suivi(ws).parti || this.suivi(ws).secours) return;
    this.marquerParti(ws);
    const role = this.role(ws);
    const limite = (await this.lireEtat())?.verifiee?.limite;
    if (limite) {
      this.envoyer(role === "pc" ? "aidant" : "pc", { t: "depart" });
      await this.ctx.storage.setAlarm(Math.min(limite, Date.now() + ABSENCE_MAXIMUM_MS));
    } else if (role === "pc") await this.terminer(AUTRE_PARTI, "PC d\xE9connect\xE9");
    else this.envoyer("pc", { t: "depart" });
  }
  async terminer(motif, texte) {
    for (const ws of this.ctx.getWebSockets()) {
      this.marquerParti(ws);
      if (ws.readyState === WebSocket.OPEN) ws.close(motif, texte);
    }
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
  }
  async envoyerRelais() {
    const iceServers = await identifiantsRelais(this.env);
    const jetons = { pc: tirerBillet(), aidant: tirerBillet() };
    const empreintes = { pc: await empreinte(jetons.pc), aidant: await empreinte(jetons.aidant) };
    const etat = await this.lireEtat();
    if (!etat?.verifiee) return;
    await this.ctx.storage.put("etat", { ...etat, verifiee: { ...etat.verifiee, jetons: empreintes } });
    this.envoyer("pc", { t: "relais", iceServers, secours: jetons.pc });
    this.envoyer("aidant", { t: "relais", iceServers, secours: jetons.aidant });
  }
  envoyer(role, message) {
    this.transmettre(role, JSON.stringify(message));
  }
  transmettre(role, message) {
    for (const ws of this.ouverts(role)) ws.send(message);
  }
  present = /* @__PURE__ */ __name((role) => this.ouverts(role).length > 0, "present");
  ouverts = /* @__PURE__ */ __name((role) => this.ctx.getWebSockets(role).filter((ws) => ws.readyState === WebSocket.OPEN && !this.suivi(ws).parti), "ouverts");
  secours = /* @__PURE__ */ __name((role) => this.ctx.getWebSockets(`secours-${role}`).filter((ws) => ws.readyState === WebSocket.OPEN), "secours");
  suivi = /* @__PURE__ */ __name((ws) => ws.deserializeAttachment(), "suivi");
  marquerParti = /* @__PURE__ */ __name((ws) => ws.serializeAttachment({ ...this.suivi(ws), parti: true }), "marquerParti");
  role = /* @__PURE__ */ __name((ws) => this.ctx.getTags(ws)[0], "role");
  lireEtat = /* @__PURE__ */ __name(() => this.ctx.storage.get("etat"), "lireEtat");
};
var hexa = /* @__PURE__ */ __name((octets) => [...octets].map((o) => o.toString(16).padStart(2, "0")).join(""), "hexa");
var tirerBillet = /* @__PURE__ */ __name(() => hexa(crypto.getRandomValues(new Uint8Array(32))), "tirerBillet");
var empreinte = /* @__PURE__ */ __name(async (texte) => hexa(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(texte)))), "empreinte");
var tropLong = /* @__PURE__ */ __name((message) => new TextEncoder().encode(message).length > TAILLE_MAXIMUM, "tropLong");
function lire(message) {
  if (typeof message !== "string" || tropLong(message)) return null;
  try {
    return JSON.parse(message);
  } catch {
    return null;
  }
}
__name(lire, "lire");

// src/index.ts
var TIRAGES_MAXIMUM = 10;
var refus = /* @__PURE__ */ __name((status) => new Response(null, { status }), "refus");
var index_default = {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    const [, secours, role, code] = /^\/(secours\/)?(pc|aidant)\/(\d{6})$/.exec(pathname) ?? [];
    if (pathname !== "/pc" && !code) return refus(404);
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return refus(426);
    const ip = request.headers.get("CF-Connecting-IP") ?? "inconnue";
    if (!(await env.LIMITE_IP.limit({ key: (secours ?? "") + reseau(ip) })).success) return refus(429);
    if (role === "pc" && !request.headers.has("Depano-Billet")) return refus(404);
    if (code) return seance(env, code).fetch(request);
    for (let i = 0; i < TIRAGES_MAXIMUM; i++) {
      const tire = tirerCode();
      if (await seance(env, tire).reserver())
        return seance(env, tire).fetch(new Request(`https://seance/pc/${tire}`, request));
    }
    return refus(503);
  }
};
var seance = /* @__PURE__ */ __name((env, code) => env.SEANCES.get(env.SEANCES.idFromName(code)), "seance");
function reseau(ip) {
  if (!ip.includes(":") || ip.includes(".")) return ip;
  const [debut = "", fin] = ip.split("::");
  const groupes = debut ? debut.split(":") : [];
  if (fin !== void 0) {
    const suite = fin ? fin.split(":") : [];
    while (groupes.length + suite.length < 8) groupes.push("0");
    groupes.push(...suite);
  }
  return groupes.slice(0, 4).map((g) => parseInt(g, 16).toString(16)).join(":");
}
__name(reseau, "reseau");
function tirerCode() {
  const limite = 4294e6;
  const tirage = new Uint32Array(1);
  do
    crypto.getRandomValues(tirage);
  while (tirage[0] >= limite);
  return String(tirage[0] % 1e6).padStart(6, "0");
}
__name(tirerCode, "tirerCode");
export {
  Seance,
  index_default as default
};
