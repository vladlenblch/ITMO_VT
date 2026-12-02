% Dota 2

% ==================================================
% hero(X) - X является героем в Dota 2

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

% ==================================================
% item(X) - X является предметом в Dota 2

item(black_king_bar).
item(power_treads).
item(travel_boots).
item(heart_of_tarrasque).
item(assault_cuirass).

% ==================================================
% role(X) - X является ролью в Dota 2

role(carry).
role(mid).
role(offlane).
role(soft_support).
role(hard_support).

% ==================================================
% attribute(X) - X является атрибутом в Dota 2

attribute(strength).
attribute(agility).
attribute(intelligence).
attribute(universal).

% ==================================================
% lane(X) - X является линией в Dota 2

lane(off_lane).
lane(mid_lane).
lane(easy_lane).


% ==================================================
% ==================================================


% ==================================================
% has_attribute(Hero, Attribute) - определяет основной атрибут героя

has_attribute(naga_siren, agility).
has_attribute(phantom_lancer, agility).
has_attribute(terrorblade, agility).
has_attribute(phantom_assassin, agility).
has_attribute(morphling, agility).
has_attribute(drow_ranger, agility).

% ==================================================
% has_role(Hero, Role) - определяет основную роль героя

has_role(naga_siren, carry).
has_role(phantom_lancer, carry).
has_role(phantom_assassin, carry).
has_role(shadow_fiend, mid).
has_role(broodmother, offlane).

% ==================================================
% buys_item(Hero, Item) - определяет предметы, которые обычно покупает герой

buys_item(phantom_assassin, black_king_bar).
buys_item(terrorblade, power_treads).

% ==================================================
% plays_lane(Hero, Lane) - определяет линию, на которой обычно играет герой

plays_lane(shadow_fiend, mid_lane).

% ==================================================
% counters(Hero1, Hero2) - Hero1 хорошо играет против Hero2

counters(phantom_lancer, phantom_assassin).


% ==================================================
% ==================================================


% agility_hero(X) - герой имеет основной атрибут agility

agility_hero(X) :-
    hero(X),
    has_attribute(X, agility).

% ==================================================
% carry_hero(X) - герой играет на позиции carry

carry_hero(X) :-
    hero(X),
    has_role(X, carry).

% ==================================================
% core_hero(X) - герой является core, если играет за carry или mid

core_hero(X) :-
    hero(X),
    (
        has_role(X, carry);
        has_role(X, mid)
    ).

% ==================================================
% agility_carry(X) - герой одновременно имеет agility и играет carry

agility_carry(X) :-
    hero(X),
    has_attribute(X, agility),
    has_role(X, carry).

% ==================================================
% mid_player(X) - герой играет на средней линии

mid_player(X) :-
    hero(X),
    has_role(X, mid),
    plays_lane(X, mid_lane).

% ==================================================
% bkb_carry(X) - carry-герой, который покупает Black King Bar

bkb_carry(X) :-
    hero(X),
    has_role(X, carry),
    buys_item(X, black_king_bar).

% ==================================================
% not_carry(X) - герой существует в базе, но для него не указана роль carry

not_carry(X) :-
    hero(X),
    \+ has_role(X, carry).
