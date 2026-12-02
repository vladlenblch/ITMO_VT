:- consult('knowledge_base.pl').

:- initialization(main, main).

% ==================================================
% MAIN
% ==================================================

main :-
    writeln('Dota 2 Hero RecSys'),
    nl,

    writeln('Введите значения по одному. При ошибке поле будет запрошено снова.'),
    nl,

    ask_value(role, Role),
    ask_value(attribute, Attribute),
    ask_value(lane, Lane),
    ask_value(enemy, Enemy),

    nl,
    writeln('Поиск подходящих героев'),
    nl,
    recommend(Role, Attribute, Lane, Enemy).

% ==================================================
% INPUT
% ==================================================

field_prompt(role, 'Роль (carry, mid, offlane, soft_support, hard_support)').
field_prompt(attribute, 'Атрибут (strength, agility, intelligence, universal)').
field_prompt(lane, 'Линия (easy_lane, mid_lane, off_lane)').
field_prompt(enemy, 'Герой противника (например, phantom_lancer)').

ask_value(Type, Value) :-
    field_prompt(Type, Prompt),              % Выбираем подсказку для текущего поля.
    format('~w: ', [Prompt]),
    flush_output,                            % Показываем вопрос до ожидания ответа.
    read_line_to_string(user_input, Input),
    (
        Input == end_of_file                 % == проверяет точное совпадение: поток ввода закрыт.
    ->
        nl,
        writeln('Ввод завершён.'),
        halt                                 % Завершаем программу, чтобы не спрашивать бесконечно.
    ;
        normalize_value(Type, Input, Value)  % Нормализуем и проверяем ответ.
    ->
        true                                 % Значение принято; переходим к следующему полю.
    ;
        ask_value(Type, Value)               % Ошибка: рекурсивно спрашиваем это же поле снова.
    ).

% Приведение регистра, пробелов и дефисов к единому виду.

normalize_token(Input, Token) :-
    normalize_space(string(Trimmed), Input),
    string_lower(Trimmed, Lower),
    split_string(Lower, " -", " -", Words),
    atomic_list_concat(Words, '_', Token).

normalize_value(Type, Input, Value) :-
    normalize_token(Input, Token),
    (
        synonym(Type, Token, Canonical)
    ->
        Value = Canonical
    ;
        Value = Token
    ),
    (
        valid_value(Type, Value)
    ->
        true
    ;
        format('Error: unknown value for field "~w": ~w.~n', [Type, Token]),
        fail
    ).

valid_value(role, Value) :- role(Value).
valid_value(attribute, Value) :- attribute(Value).
valid_value(lane, Value) :- lane(Value).
valid_value(enemy, Value) :- hero(Value).

% Минимальный словарь часто используемых синонимов и сокращений.

synonym(role, pos1, carry).
synonym(role, pos2, mid).
synonym(role, pos3, offlane).
synonym(role, pos4, soft_support).
synonym(role, pos5, hard_support).
synonym(role, 'керри', carry).
synonym(role, 'мид', mid).
synonym(role, 'оффлейн', offlane).

synonym(attribute, agi, agility).
synonym(attribute, str, strength).
synonym(attribute, int, intelligence).
synonym(attribute, uni, universal).
synonym(attribute, 'ловкость', agility).
synonym(attribute, 'сила', strength).
synonym(attribute, 'интеллект', intelligence).
synonym(attribute, 'универсал', universal).

synonym(lane, safe_lane, easy_lane).
synonym(lane, safelane, easy_lane).
synonym(lane, center, mid_lane).
synonym(lane, hard_lane, off_lane).
synonym(lane, 'лёгкая', easy_lane).
synonym(lane, 'центр', mid_lane).
synonym(lane, 'сложная', off_lane).

synonym(enemy, pa, phantom_assassin).
synonym(enemy, pl, phantom_lancer).
synonym(enemy, sf, shadow_fiend).
synonym(enemy, cm, crystal_maiden).

% ==================================================
% RECOMMENDATION
% ==================================================

recommend(Role, Attribute, Lane, Enemy) :-
    findall(
        Hero,
        recommend_counter_hero(
            Hero,
            Attribute,
            Role,
            Lane,
            Enemy
        ),
        CounterHeroes
    ),

    findall(
        Hero,
        recommend_hero(
            Hero,
            Attribute,
            Role,
            Lane
        ),
        Heroes
    ),

    print_result(CounterHeroes, Heroes, Enemy).

% ==================================================
% OUTPUT
% ==================================================

% Если найдены герои, которые еще и контрят противника

print_result(CounterHeroes, _, Enemy) :-
    CounterHeroes \= [],
    write('Герои с хорошим матчапом против '),
    writeln(Enemy),
    print_heroes(CounterHeroes).

% Если контрпиков нет, выводим обычные рекомендации

print_result([], Heroes, _) :-
    Heroes \= [],
    writeln('Точного контрпика не найдено.'),
    writeln('Подходящие герои по вашим предпочтениям:'),
    print_heroes(Heroes).

% Если вообще ничего не найдено

print_result([], [], _) :-
    writeln('Подходящих героев не найдено.').

% ==================================================
% HERO LIST OUTPUT
% ==================================================

print_heroes([]).

print_heroes([Hero | Rest]) :-
    write('- '),
    writeln(Hero),
    print_heroes(Rest).
