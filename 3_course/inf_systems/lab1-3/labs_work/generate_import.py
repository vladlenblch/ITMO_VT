import argparse
import json
import random
from pathlib import Path
from uuid import uuid4


def main():
    parser = argparse.ArgumentParser(description="Генерация JSON для импорта учебных групп")
    parser.add_argument("count", type=int, help="Количество групп")
    parser.add_argument("--repeat", action="store_true", help="Повторить первую группу в конце файла")
    parser.add_argument("-o", "--output", default="import-data.json", help="Путь к JSON-файлу")
    args = parser.parse_args()
    if args.count < 1 or (args.repeat and args.count < 2):
        parser.error("Нужно минимум 1 группа, с повторениями — минимум 2")

    batch = uuid4().hex
    location_x = int(batch[:15], 16)
    colors = ["RED", "YELLOW", "WHITE"]
    rows = []
    for i in range(args.count):
        rows.append({
            "name": f"Группа-{batch}-{i + 1}",
            "coordinates": {"x": round(random.uniform(-400, 1000), 2), "y": random.randint(-900, 1000)},
            "studentsCount": random.randint(10, 40),
            "expelledStudents": random.randint(1, 3),
            "transferredStudents": random.randint(1, 5),
            "formOfEducation": random.choice(["DISTANCE_EDUCATION", "FULL_TIME_EDUCATION", "EVENING_CLASSES"]),
            "shouldBeExpelled": random.randint(1, 5),
            "averageMark": round(random.uniform(50, 100), 2),
            "semesterEnum": random.choice(["FIRST", "SECOND", "THIRD", "FIFTH", "SEVENTH"]),
            "groupAdmin": {
                "name": f"Администратор {i + 1}",
                "eyeColor": random.choice(colors),
                "hairColor": random.choice(colors),
                "birthday": f"{random.randint(1995, 2006)}-{random.randint(1, 12):02}-{random.randint(1, 28):02}",
                "passportID": f"{batch}-{i + 1}",
                "nationality": random.choice(["USA", "CHINA", "VATICAN", "SOUTH_KOREA"]),
                "location": {"x": location_x, "y": i, "z": 0, "name": f"Местоположение {i + 1}"},
            },
        })
    if args.repeat:
        rows[-1] = rows[0]
    Path(args.output).write_text(json.dumps(rows, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Создан {args.output}: {len(rows)} групп")


if __name__ == "__main__":
    main()
