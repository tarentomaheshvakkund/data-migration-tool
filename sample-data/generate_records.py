"""Generate 1,000,000 (10 lakh) records as a CSV file for the 'records' table."""

import csv
import uuid
import random
import json
from datetime import datetime, timedelta

OUTPUT_FILE = "records_10lakh.csv"
TOTAL_ROWS = 1_000_000

# Sample pools for realistic data
CATEGORIES = ["Education", "Health", "Finance", "Technology", "Agriculture", "Defence", "Transport", "Energy"]
STATUSES = ["ACTIVE", "INACTIVE", "PENDING", "ARCHIVED", "DRAFT"]
SOURCES = ["PORTAL", "API", "BULK_UPLOAD", "MANUAL", "MIGRATION"]
DEPARTMENTS = ["DoE", "MoHFW", "MoF", "MeitY", "MoA", "MoD", "MoRT", "MoPNG", "DOPT", "MHA"]
REGIONS = ["North", "South", "East", "West", "Central", "Northeast"]
PRIORITIES = ["LOW", "MEDIUM", "HIGH", "CRITICAL"]
TYPES = ["COURSE", "PROGRAM", "ASSESSMENT", "CERTIFICATION", "MODULE", "RESOURCE"]
DOMAINS = ["gov.in", "nic.in", "igot.gov.in", "example.gov.in"]

COLUMNS = [
    "id", "name", "description", "category", "status", "source",
    "department", "region", "priority", "type", "owner", "email",
    "phone", "metadata", "attributes", "configuration", "tags",
    "notes", "active", "created_at", "updated_at"
]

BASE_DATE = datetime(2020, 1, 1)
DATE_RANGE_DAYS = 2000  # ~5.5 years


def random_timestamp():
    offset = random.randint(0, DATE_RANGE_DAYS * 86400)
    return (BASE_DATE + timedelta(seconds=offset)).strftime("%Y-%m-%dT%H:%M:%S")


def generate_row(i: int) -> list:
    uid = str(uuid.uuid4())
    name = f"Record-{i}"
    description = f"Auto-generated record number {i}"
    category = random.choice(CATEGORIES)
    status = random.choice(STATUSES)
    source = random.choice(SOURCES)
    department = random.choice(DEPARTMENTS)
    region = random.choice(REGIONS)
    priority = random.choice(PRIORITIES)
    rtype = random.choice(TYPES)
    owner = f"user_{random.randint(1, 50000)}"
    domain = random.choice(DOMAINS)
    email = f"{owner}@{domain}"
    phone = f"+91{random.randint(7000000000, 9999999999)}"
    metadata = json.dumps({"version": random.randint(1, 5), "lang": random.choice(["en", "hi", "ta", "te"])})
    attributes = json.dumps({"score": round(random.uniform(0, 100), 2)})
    configuration = json.dumps({"retry": random.choice([True, False])})
    tags = json.dumps(random.sample(["gov", "igot", "training", "skill", "mandatory", "elective"], k=random.randint(1, 4)))
    notes = f"Batch insert row {i}" if random.random() < 0.3 else ""
    active = random.choice(["true", "false"])
    created_at = random_timestamp()
    updated_at = random_timestamp()

    return [
        uid, name, description, category, status, source,
        department, region, priority, rtype, owner, email,
        phone, metadata, attributes, configuration, tags,
        notes, active, created_at, updated_at
    ]


def main():
    print(f"Generating {TOTAL_ROWS:,} records → {OUTPUT_FILE}")
    with open(OUTPUT_FILE, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(COLUMNS)
        for i in range(1, TOTAL_ROWS + 1):
            writer.writerow(generate_row(i))
            if i % 100_000 == 0:
                print(f"  {i:>10,} rows written...")
    print("Done.")


if __name__ == "__main__":
    main()
