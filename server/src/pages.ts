/** Who answers for the game. Shown on public pages, so it comes from the server's settings. */
export type Contact = { name: string; email: string };

const STYLE = `
  :root { color-scheme: dark; }
  body { margin: 0; background: #171724; color: #f7f0dc; font: 18px/1.6 system-ui, sans-serif; }
  main { max-width: 42rem; margin: 0 auto; padding: 2rem 1.25rem 4rem; }
  h1 { line-height: 1.2; } h2 { margin-top: 2rem; font-size: 1.25rem; } a { color: #f0ba3b; }
`;

const escapeHtml = (text: string) =>
  text.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

/** Every character as a code. Browsers show it as usual, but simple address collectors don't recognise it. */
const disguise = (text: string) => Array.from(text, (c) => `&#${c.codePointAt(0)};`).join("");

const page = (lang: string, title: string, body: string) => `<!doctype html>
<html lang="${lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title} – Vankilapako</title>
<style>${STYLE}</style>
</head>
<body><main>
<h1>${title}</h1>
${body}
</main></body>
</html>
`;

type Parts = { name: string; email: string };

const privacyFi = ({ name, email }: Parts) => page("fi", "Vankilapako: tietosuojaseloste", `
<p><a href="/privacy" hreflang="en">In English</a></p>
<p>Vankilapako on korttipeli. Se ei kysy sähköpostia, puhelinnumeroa tai salasanaa, eikä siinä ole mainoksia
eikä käytön seurantaa.</p>
<h2>Yhteystiedot</h2>
<p>Pelin on tehnyt ja sitä ylläpitää ${name}. Jos sinulla on kysyttävää tiedoistasi, kirjoita: ${email}</p>
<h2>Mitä tallennetaan ja miksi</h2>
<ul>
<li><strong>Pelaajatunnus:</strong> peli luo satunnaisen tunnuksen, kun avaat sen ensimmäisen kerran. Puhelin säilyttää
tunnuksen, ja palvelin tallentaa siitä tiivisteen ja luontiajan. Niin palvelin tietää, kenen peli on kesken.</li>
<li><strong>Pelitiedot:</strong> päivän pakka, arvauksesi, putkesi ja pakojesi määrä. Peli ei toimi ilman niitä.</li>
<li><strong>Selliosasto, jos liityt sellaiseen:</strong> antamasi nimi, osasto ja liittymisaika. Osaston muut jäsenet
näkevät nimesi ja miten päivän pakosi sujui. Nimen ei tarvitse olla oikea nimesi.</li>
<li><strong>Ilmoitukset, jos sallit ne:</strong> osoite, johon Google toimittaa puhelimesi ilmoitukset, ja viimeisimmän
muistutuksen päivä.</li>
<li><strong>IP-osoite:</strong> palvelin käyttää sitä väärinkäytön estämiseen, ja se voi näkyä palvelimen teknisissä
lokeissa.</li>
</ul>
<p>Käsittely on tarpeen pelin tarjoamiseksi ja sen suojaamiseksi väärinkäytöltä. Ilmoitukset perustuvat suostumukseesi,
jonka voit perua pelissä tai puhelimen asetuksissa.</p>
<h2>Kenelle tietoja annetaan</h2>
<p>Tietoja ei myydä. Ilmoitukset kulkevat Googlen Firebase Cloud Messaging -palvelun kautta, joten Google käsittelee
puhelimesi ilmoitusosoitetta ja ilmoitusten tekstejä, joissa voi olla sellitoverien nimiä. Google voi käsitellä niitä
myös EU:n ulkopuolella.</p>
<h2>Suojaus ja säilytys</h2>
<p>Yhteys palvelimeen on salattu. Tiedot säilyvät, kunnes poistat ne. Jos poistut selliosastosta, nimesi poistetaan heti.
Pelkkä sovelluksen poistaminen puhelimesta ei poista tietoja palvelimelta.</p>
<h2>Tietojen poistaminen ja oikeutesi</h2>
<p><a href="/poista-tiedot">Näin poistat tietosi.</a> Voit myös pyytää nähdä tai korjata tietosi kirjoittamalla
yllä olevaan osoitteeseen. Voit valittaa tietosuojavaltuutetulle: <a href="https://tietosuoja.fi">tietosuoja.fi</a>.</p>
<p>Peli on tarkoitettu 13 vuotta täyttäneille.</p>
<p>Päivitetty 31.12.2026.</p>`);

const privacyEn = ({ name, email }: Parts) => page("en", "Vankilapako: privacy policy", `
<p><a href="/tietosuoja" hreflang="fi">Suomeksi</a></p>
<p>Vankilapako is a card game. It doesn't ask for an email address, phone number or password, and it has no ads
or usage tracking.</p>
<h2>Contact</h2>
<p>The game is made and run by ${name}. If you have any questions about your data, write to ${email}</p>
<h2>What is stored and why</h2>
<ul>
<li><strong>Player ID:</strong> the game makes a random ID when you first open it. The phone keeps it, and the server
stores a hash of it and the time it was made. This is how the server knows whose game it is.</li>
<li><strong>Game data:</strong> the day's deck, your guesses, your streak and your number of escapes. The game can't work
without them.</li>
<li><strong>Cell block, if you join one:</strong> the name you give, the block and when you joined. Other members see your
name and how your escape went that day. It doesn't have to be your real name.</li>
<li><strong>Notifications, if you allow them:</strong> the address Google uses to deliver notifications to your phone, and
the date of the last reminder.</li>
<li><strong>IP address:</strong> the server uses it to prevent abuse, and it may appear in the server's technical logs.</li>
</ul>
<p>This is needed to provide the game and protect it from abuse. Notifications are based on your consent, which you can
withdraw in the game or in the phone's settings.</p>
<h2>Who receives data</h2>
<p>Data is never sold. Notifications travel through Google's Firebase Cloud Messaging, so Google processes your phone's
notification address and the texts, which can include cell mates' names. Google may also process them outside the EU.</p>
<h2>Security and retention</h2>
<p>The connection to the server is encrypted. Data is kept until you delete it. If you leave a cell block, your name is
deleted at once. Only uninstalling the app doesn't delete data from the server.</p>
<h2>Deletion and your rights</h2>
<p><a href="/delete-data">How to delete your data.</a> You can also ask to see or correct your data by writing to
the address above. You can complain to the Finnish Data Protection Ombudsman: <a href="https://tietosuoja.fi/en">tietosuoja.fi</a>.</p>
<p>The game is meant for people aged 13 and over.</p>
<p>Updated 31 December 2026.</p>`);

const deletionFi = ({ name, email }: Parts) => page("fi", "Vankilapako: poista tietosi", `
<p><a href="/delete-data" hreflang="en">In English</a></p>
<h2>Android-pelissä</h2>
<p>Avaa Selliosasto-ikkuna pelin yläreunasta ja asetukset ikkunan kulman rattaasta. Valitse <strong>Poista
tietoni</strong>. Tiedot poistetaan heti.</p>
<h2>Ilman peliä</h2>
<p>Lähetä sähköpostia osoitteeseen ${email}. Kerro nimesi selliosastossa ja osaston liittymiskoodi, jotta oikea
pelaaja löytyy. Pyyntö käsitellään viimeistään kuukaudessa.</p>
<p>Jos et ole selliosastossa, palvelimella ei ole nimeäsi tai muuta tietoa, josta sinut tunnistaisi. Poista tiedot
silloin pelissä, tai kirjoita, niin katsotaan, löytyykö pelaaja muulla tavalla.</p>
<h2>Mitä poistetaan</h2>
<p>Pelaajatunnus, arvaukset, pakojen määrä, nimesi, selliosaston jäsenyys ja ilmoitusosoite. Poistoa ei voi perua.
IP-osoite voi säilyä palvelimen teknisissä lokeissa, kunnes ne poistuvat.</p>
<p>Pelin on tehnyt ja sitä ylläpitää ${name}. <a href="/tietosuoja">Tietosuojaseloste</a></p>`);

const deletionEn = ({ name, email }: Parts) => page("en", "Vankilapako: delete your data", `
<p><a href="/poista-tiedot" hreflang="fi">Suomeksi</a></p>
<h2>In the Android game</h2>
<p>Open the cell block window (<em>Selliosasto</em>) at the top of the game, then the settings from the gear in
its corner. Choose <strong>Poista tietoni</strong>. The data is deleted at once.</p>
<h2>Without the game</h2>
<p>Send an email to ${email}. Include your name in the cell block and the block's join code, so that the right player can
be found. Requests are handled within a month.</p>
<p>If you aren't in a cell block, the server has no name or other detail that identifies you. Delete the data in the
game, or write to us and we'll see whether the player can be found another way.</p>
<h2>What is deleted</h2>
<p>Your player ID, guesses, number of escapes, name, cell block membership and notification address. This can't be undone.
An IP address may remain in the server's technical logs until they expire.</p>
<p>The game is made and run by ${name}. <a href="/privacy">Privacy policy</a></p>`);

const PAGES: Record<string, (parts: Parts) => string> = {
  "/tietosuoja": privacyFi,
  "/privacy": privacyEn,
  "/poista-tiedot": deletionFi,
  "/delete-data": deletionEn,
};

/** The public pages by path. Without a contact there are none, as they would be incomplete. */
export function buildPages(contact: Contact | undefined): Map<string, string> {
  if (!contact) return new Map();
  const parts = { name: escapeHtml(contact.name), email: `<a href="${disguise(`mailto:${contact.email}`)}">${disguise(contact.email)}</a>` };
  return new Map(Object.entries(PAGES).map(([path, render]) => [path, render(parts)]));
}
