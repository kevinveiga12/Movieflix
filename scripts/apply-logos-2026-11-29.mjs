/**
 * Preenche o logo oficial de cada canal prioritário.
 *
 * Os logos vêm do avatar do canal oficial no YouTube (mesma marca que a
 * emissora usa no ar). `band-sports` e `tv-camara` não têm canal com avatar
 * público — ficam com o logo que já tinham (ou vazio), sem inventar URL.
 *
 * Rodar: node scripts/apply-logos-2026-11-29.mjs
 */
import { readFileSync, writeFileSync } from 'node:fs'

const PATH = new URL('../server/data/live-priority.json', import.meta.url)
const p = JSON.parse(readFileSync(PATH, 'utf8'))

const LOGOS = {
  record:
    'https://yt3.googleusercontent.com/9GrjdnZYbKM6F4uWXI8aM6D-7o9AsqCMnR0x-k8auFI_44JXGA6uYpHzpDRhbweKiTEFwYcsTQ=s320-c-k-c0x00ffffff-no-rj',
  sbt: 'https://yt3.googleusercontent.com/eHls-ZIV9thSqxHSakoKW2hA75Yr66dI5pbQwvH23KnzxUPqpDRNGFbKiQAercykSLvBZfMKvw=s320-c-k-c0x00ffffff-no-rj',
  'tv-cultura':
    'https://yt3.googleusercontent.com/qYagKsPfABygo6iadsT5w03ix8jqNd7Q8taB9TsvyEcvsSz5fg9WmTKBdgtW49bL6jEq-BjX1g=s320-c-k-c0x00ffffff-no-rj',
  'tv-brasil':
    'https://yt3.googleusercontent.com/vUaFvTYgEV4KCQlcURn_zb7G1Js5ul9dXFatiPN-0sJVAYb52_nyGlXzuloVQ8VWy-Hm97dk7w=s320-c-k-c0x00ffffff-no-rj',
  redetv:
    'https://yt3.googleusercontent.com/CTFU2P7tW43punwV3olirWyw_I5tKS1YzMe6JfeBmWw09ipCy_6GW2uE9EjX8T63pgLIsiJdBpA=s320-c-k-c0x00ffffff-no-rj',
  'record-news':
    'https://yt3.googleusercontent.com/HCLS0suaZ1ZqXvIzGsxElF0RKkonHsd7LqMsgJOoJhtHcrj2sS61NYSciv7okzmIQ5Fj9gRyZA=s320-c-k-c0x00ffffff-no-rj',
  'sbt-news':
    'https://yt3.googleusercontent.com/3_uPF3ufjORBgR9Ii_4XoSw92CeIWI2FabiuH-kXT321ykNrWC0bmpdsmm7bdzlynDiX3Qx2ZQ=s320-c-k-c0x00ffffff-no-rj',
  'cnn-brasil':
    'https://yt3.googleusercontent.com/5YL-zwHIAMhDZkRYCxzcPJBI4UwN5cuthbsYdtaqvWelN1xer6VtAurbBtf6XVG7wrevPs_0=s320-c-k-c0x00ffffff-no-rj',
  'band-news':
    'https://yt3.googleusercontent.com/ytc/AIdro_mBX5E4GXrRPd0gSLN87j39hr4pqq15CtiV1zN1f0IBmw=s320-c-k-c0x00ffffff-no-rj',
  espn: 'https://yt3.googleusercontent.com/atSFp-_qcwnDISOTP77d1_noGzZ0fQ-ogLumFMNzdDJVWbJwueHbDeeSAezGe0gKgf9zmx8YgQ=s320-c-k-c0x00ffffff-no-rj',
  'canal-gov':
    'https://yt3.googleusercontent.com/x4z0ZuhvPPSrUqYhWIpwhAEbtVL1oTXwG52AYl-ju9Qhs7fLY2qbU-EzH7YA6Xkxl0Nk7td5=s320-c-k-c0x00ffffff-no-rj',
  'rede-brasil':
    'https://yt3.googleusercontent.com/ytc/AIdro_mXMyPYvA17FN2p_8fWs8AUjPL7M37k4wx8nhGDdmaeGg=s320-c-k-c0x00ffffff-no-rj',
  loading:
    'https://yt3.googleusercontent.com/ytc/AIdro_kPPqvfXJeV9LMfbhK8sHmPe3lNxdEV3H4JjZi9xgDOyQ=s320-c-k-c0x00ffffff-no-rj',
  'cultura-fast':
    'https://yt3.googleusercontent.com/qYagKsPfABygo6iadsT5w03ix8jqNd7Q8taB9TsvyEcvsSz5fg9WmTKBdgtW49bL6jEq-BjX1g=s320-c-k-c0x00ffffff-no-rj',
  'jovem-pan-news':
    'https://yt3.googleusercontent.com/ceWsIRiUn75sLwoPwHZgsIzwmjBJd_SzaHkyS3h1pXZ3hDQ6orkYvm8UL66yaF7SQdRpGHZGWQ=s320-c-k-c0x00ffffff-no-rj',
  globo:
    'https://yt3.googleusercontent.com/mDApdDQc1vusqdXyNWWMXFFCpIbDQiCuOi3WPdm5hqS6RRu9gdaVkRU267UJKqafEgxgu__ZNQ=s320-c-k-c0x00ffffff-no-rj',
  band: 'https://yt3.googleusercontent.com/qqad5hNhAtWZblXQwSFFki_sqD0xied7pUw3con6MAsAenTbt0ZF6r0lqP3BCl8ZWQw_PyyOKA=s320-c-k-c0x00ffffff-no-rj',
  'globo-news':
    'https://yt3.googleusercontent.com/EPbkNb6s7LnU4mE0ZH4C4-hEt-XcxnTC5DzWhxh7EVFwseSMWC2p6E88xBlOoQXzD-5exgYAcQ=s320-c-k-c0x00ffffff-no-rj',
  'tv-senado':
    'https://yt3.googleusercontent.com/iVAmyh_VO7bzOOiR-kZL_uWLdX1cb5UJ8Pe1l1OCRiIvcT4GaYYg3_lz-fsSEn367kDILwtlig=s320-c-k-c0x00ffffff-no-rj',
}

let n = 0
for (const c of p.channels) {
  const logo = LOGOS[c.id]
  if (logo && !c.logo) {
    c.logo = logo
    n++
  }
}
writeFileSync(PATH, JSON.stringify(p, null, 2) + '\n')
console.log(`logos aplicados: ${n}`)
for (const c of p.channels) {
  console.log(c.id.padEnd(18), /^https:\/\//i.test(c.logo || '') ? 'logo OK' : 'sem logo')
}
