import { MUSCLES, RANKS } from "./model.mjs";

const ranksById = new Map(RANKS.map((rank) => [rank.id, rank]));
let regionsRequest;

export function loadBodyRegions() {
  regionsRequest ??= fetch("./body-regions.json").then((response) => {
    if (!response.ok) throw new Error("Não foi possível carregar o mapa muscular.");
    return response.json();
  }).catch((error) => {
    regionsRequest = null;
    throw error;
  });
  return regionsRequest;
}

export function muscleName(id) {
  return MUSCLES.find((muscle) => muscle.id === id)?.name || id;
}

export function renderBodyFigure({ figure, side, regions, rankId, selectedMuscle, label, escape: e }) {
  const shape = figure === "FEMALE" ? "female" : "male";
  const back = side === "BACK";
  const image = `anatomy_${shape}_${back ? "back" : "front"}.png`;
  const interactive = selectedMuscle != null;
  const descriptions = new Set();
  const paths = (regions?.[shape + (back ? "Back" : "Front")] ?? []).map(({ group, d, paired }) => {
    const rank = ranksById.get(rankId(group)) ?? RANKS[0];
    const unranked = rank.id === "NONE";
    if (!interactive && unranked) return "";
    const description = muscleName(group) + ", " + rank.name;
    descriptions.add(description);
    const selected = group === selectedMuscle;
    const buttonAttributes = interactive ? ' class="muscle-region" data-action="select-muscle" data-muscle="' + e(group) +
      '" data-focus-id="muscle-' + e(group) + '" tabindex="0" role="button" aria-label="' + e(description) + '"' : "";
    const path = '<path' + buttonAttributes + ' d="' + e(d) + '" fill="' + (unranked ? "#ffffff" : rank.color) +
      '" fill-opacity="' + (unranked ? "0.001" : "0.74") + '"' +
      (selected ? ' stroke="#f9fafc" stroke-width="3.5"' : "") + '>' +
      (interactive ? "" : '<title>' + e(description) + '</title>') + '</path>';
    return path + (paired ? path.replace('<path', '<path transform="translate(430 0) scale(-1 1)"') : "");
  }).join("");
  const figureLabel = label + ', vista de ' + (back ? "costas" : "frente");
  const svgLabel = interactive ? 'role="group" aria-label="Selecionar músculo"' : 'role="img" aria-label="' +
    e([figureLabel, ...descriptions].join(". ")) + '"';
  return '<div class="body-figure"><img src="./assets/' + image + '" alt="' + (interactive ? e(figureLabel) : "") + '">' +
    '<svg viewBox="0 0 430 780" ' + svgLabel + '>' + paths + '</svg></div>';
}
