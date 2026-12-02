% Dota 2

% ==================================================
% HEROES
% ==================================================

% hero(X) - X является героем в Dota 2

% Agility
hero(naga_siren).
hero(phantom_lancer).
hero(terrorblade).
hero(phantom_assassin).
hero(morphling).
hero(drow_ranger).
hero(luna).
hero(broodmother).
hero(faceless_void).
hero(shadow_fiend).

% Strength
hero(axe).
hero(bristleback).
hero(centaur_warrunner).
hero(sven).
hero(tidehunter).

% Intelligence
hero(crystal_maiden).
hero(lion).
hero(lina).
hero(zeus).
hero(pugna).

% Universal
hero(abaddon).
hero(batrider).
hero(magnus).
hero(void_spirit).
hero(windranger).

% ==================================================
% ITEMS
% ==================================================

% item(X) - X является предметом в Dota 2

item(black_king_bar).
item(power_treads).
item(travel_boots).
item(heart_of_tarrasque).
item(assault_cuirass).
item(manta_style).
item(blink_dagger).
item(blade_mail).
item(battle_fury).
item(desolator).
item(eye_of_skadi).
item(butterfly).
item(hurricane_pike).
item(aghanims_scepter).
item(phase_boots).
item(daedalus).
item(harpoon).
item(tranquil_boots).
item(glimmer_cape).
item(arcane_boots).
item(aether_lens).
item(holy_locket).
item(force_staff).
item(radiance).

% ==================================================
% ROLES
% ==================================================

% role(X) - X является ролью в Dota 2

role(carry).
role(mid).
role(offlane).
role(soft_support).
role(hard_support).

% ==================================================
% ATTRIBUTES
% ==================================================

% attribute(X) - X является атрибутом в Dota 2

attribute(strength).
attribute(agility).
attribute(intelligence).
attribute(universal).

% ==================================================
% LANES
% ==================================================

% lane(X) - X является линией в Dota 2

lane(off_lane).
lane(mid_lane).
lane(easy_lane).

% ==================================================
% HERO ATTRIBUTES
% ==================================================

% has_attribute(Hero, Attribute) - основной тип атрибута героя

% Agility
has_attribute(naga_siren, agility).
has_attribute(phantom_lancer, agility).
has_attribute(terrorblade, agility).
has_attribute(phantom_assassin, agility).
has_attribute(morphling, agility).
has_attribute(drow_ranger, agility).
has_attribute(luna, agility).
has_attribute(broodmother, agility).
has_attribute(faceless_void, agility).
has_attribute(shadow_fiend, agility).

% Strength
has_attribute(axe, strength).
has_attribute(bristleback, strength).
has_attribute(centaur_warrunner, strength).
has_attribute(sven, strength).
has_attribute(tidehunter, strength).

% Intelligence
has_attribute(crystal_maiden, intelligence).
has_attribute(lion, intelligence).
has_attribute(lina, intelligence).
has_attribute(zeus, intelligence).
has_attribute(pugna, intelligence).

% Universal
has_attribute(abaddon, universal).
has_attribute(batrider, universal).
has_attribute(magnus, universal).
has_attribute(void_spirit, universal).
has_attribute(windranger, universal).

% ==================================================
% HERO ROLES
% ==================================================

% has_role(Hero, Role) - типичная текущая роль героя
% У гибких героев может быть указано несколько ролей

has_role(naga_siren, carry).
has_role(phantom_lancer, carry).
has_role(terrorblade, carry).
has_role(phantom_assassin, carry).
has_role(morphling, carry).
has_role(drow_ranger, carry).
has_role(luna, carry).
has_role(broodmother, mid).
has_role(faceless_void, carry).
has_role(shadow_fiend, mid).

has_role(axe, offlane).
has_role(bristleback, offlane).
has_role(centaur_warrunner, offlane).
has_role(sven, carry).
has_role(tidehunter, offlane).

has_role(crystal_maiden, hard_support).
has_role(lion, hard_support).
has_role(lion, soft_support).
has_role(lina, mid).
has_role(zeus, mid).
has_role(pugna, soft_support).

has_role(abaddon, offlane).
has_role(abaddon, hard_support).
has_role(batrider, offlane).
has_role(batrider, mid).
has_role(magnus, offlane).
has_role(void_spirit, mid).
has_role(windranger, offlane).
has_role(windranger, mid).

% ==================================================
% LANES
% ==================================================

% plays_lane(Hero, Lane) - типичная текущая линия героя
% У гибких героев может быть указано несколько линий

plays_lane(naga_siren, easy_lane).
plays_lane(phantom_lancer, easy_lane).
plays_lane(terrorblade, easy_lane).
plays_lane(phantom_assassin, easy_lane).
plays_lane(morphling, easy_lane).
plays_lane(drow_ranger, easy_lane).
plays_lane(luna, easy_lane).
plays_lane(broodmother, mid_lane).
plays_lane(faceless_void, easy_lane).
plays_lane(shadow_fiend, mid_lane).

plays_lane(axe, off_lane).
plays_lane(bristleback, off_lane).
plays_lane(centaur_warrunner, off_lane).
plays_lane(sven, easy_lane).
plays_lane(tidehunter, off_lane).

plays_lane(crystal_maiden, easy_lane).
plays_lane(lion, easy_lane).
plays_lane(lion, off_lane).
plays_lane(lina, mid_lane).
plays_lane(zeus, mid_lane).
plays_lane(pugna, off_lane).

plays_lane(abaddon, off_lane).
plays_lane(abaddon, easy_lane).
plays_lane(batrider, off_lane).
plays_lane(batrider, mid_lane).
plays_lane(magnus, off_lane).
plays_lane(void_spirit, mid_lane).
plays_lane(windranger, off_lane).
plays_lane(windranger, mid_lane).

% ==================================================
% COUNTER PICKS
% ==================================================

% counters(Hero1, Hero2) - Hero1 имеет благоприятный матчап против Hero2

counters(axe, phantom_lancer).
counters(axe, terrorblade).
counters(axe, naga_siren).
counters(axe, phantom_assassin).

counters(bristleback, phantom_assassin).

counters(centaur_warrunner, phantom_lancer).
counters(centaur_warrunner, windranger).

counters(sven, phantom_lancer).
counters(sven, naga_siren).

counters(tidehunter, phantom_lancer).
counters(tidehunter, naga_siren).

counters(lion, morphling).
counters(lina, broodmother).
counters(zeus, drow_ranger).
counters(luna, naga_siren).
counters(terrorblade, shadow_fiend).
counters(drow_ranger, luna).
counters(pugna, tidehunter).

% ==================================================
% RULES
% ==================================================

% recommend_hero(Hero, Attribute, Role, Lane)
% Герой соответствует выбранным атрибуту, роли и линии

recommend_hero(Hero, Attribute, Role, Lane) :-
    hero(Hero),
    has_attribute(Hero, Attribute),
    has_role(Hero, Role),
    plays_lane(Hero, Lane).

% ==================================================

% recommend_counter_hero(Hero, Attribute, Role, Lane, Enemy)
% Герой соответствует предпочтениям пользователя
% и имеет благоприятный матчап против выбранного противника

recommend_counter_hero(Hero, Attribute, Role, Lane, Enemy) :-
    recommend_hero(Hero, Attribute, Role, Lane),
    counters(Hero, Enemy).
