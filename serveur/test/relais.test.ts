import { expect, test } from "vitest";
import { identifiantsRelais } from "../src/relais";

const secours = [{ urls: ["stun:stun.cloudflare.com:3478"] }];
const cles = { TURN_KEY_ID: "abc", TURN_KEY_API_TOKEN: "secret" };

test("duree_des_identifiants", async () => {
  const iceServers = [{ urls: ["turns:turn.cloudflare.com:443"], username: "u", credential: "c" }];
  let recue: Request | undefined;
  const resultat = await identifiantsRelais(cles, async (adresse, options) => {
    recue = new Request(adresse as string, options as RequestInit);
    return Response.json({ iceServers }, { status: 201 });
  });
  expect(resultat).toEqual(iceServers);
  expect(recue!.method).toBe("POST");
  expect(recue!.url).toBe("https://rtc.live.cloudflare.com/v1/turn/keys/abc/credentials/generate-ice-servers");
  expect(recue!.headers.get("Authorization")).toBe("Bearer secret");
  expect(await recue!.json()).toEqual({ ttl: 7200 });
});

test("relais_non_configure_ou_en_panne", async () => {
  expect(await identifiantsRelais({}, () => { throw new Error("ne doit pas être appelé"); })).toEqual(secours);
  expect(await identifiantsRelais(cles, async () => new Response(null, { status: 500 }))).toEqual(secours);
  expect(await identifiantsRelais(cles, async () => { throw new TypeError("réseau"); })).toEqual(secours);
  expect(await identifiantsRelais(cles, async () => Response.json({}))).toEqual(secours);
});
