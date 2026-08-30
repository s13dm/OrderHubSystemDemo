"""
회원가입(POST /auth/register) 20,000건 부하 테스트 - Python 대체 스크립트
(k6 설치가 부담스러울 때 사용. requests 라이브러리만 있으면 됨: pip install requests)

실행 전:
  1. 로컬에서 앱 기동 (MySQL 켜져 있어야 함): ./gradlew bootRun
  2. pip install requests

실행:
  python3 loadtest/register_load_test.py            # 20,000건 본 실행
  python3 loadtest/register_load_test.py --smoke     # 20건만 먼저 검증
"""

import argparse
import concurrent.futures
import random
import re
import string
import time
from collections import Counter

import requests

BASE_URL = "http://localhost:8082"


def random_suffix(n: int = 8) -> str:
    return "".join(random.choices(string.ascii_lowercase + string.digits, k=n))


def register_one(index: int) -> str:
    """
    가입 시도 1건.
    반환값은 결과 분류 문자열 - Counter로 집계해서 어디서 실패했는지 구분하기 위함.
    """
    session = requests.Session()  # 세션 안에서 쿠키가 자동으로 유지됨 (JSESSIONID)
    try:
        # 1) CSRF 토큰 획득
        get_res = session.get(f"{BASE_URL}/auth/register", timeout=10)
        match = re.search(r'name="_csrf"\s+value="([^"]+)"', get_res.text)
        if not match:
            return "CSRF_MISSING"
        csrf_token = match.group(1)

        # 2) 유니크한 가입 데이터
        uid = f"{index}_{random_suffix()}"
        data = {
            "username": f"loadtest_{uid}",
            "password": "test1234",
            "confirmPassword": "test1234",
            "email": f"loadtest_{uid}@example.com",
            "_csrf": csrf_token,
        }

        # 3) 실제 가입 POST (성공 시 302 리다이렉트가 옴 - PRG 패턴)
        post_res = session.post(
            f"{BASE_URL}/auth/register",
            data=data,
            timeout=10,
            allow_redirects=False,
        )
        if post_res.status_code == 302:
            return "SUCCESS"
        return f"FAILED_{post_res.status_code}"

    except requests.exceptions.Timeout:
        return "TIMEOUT"
    except requests.exceptions.ConnectionError:
        return "CONNECTION_ERROR"
    except Exception as e:  # noqa: BLE001 - 부하 테스트에선 모든 예외를 결과로 집계하는 게 우선
        return f"ERROR_{type(e).__name__}"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--smoke", action="store_true", help="20건만 먼저 검증 실행")
    parser.add_argument("--total", type=int, default=None, help="총 요청 건수 (기본 20000, smoke면 20)")
    parser.add_argument("--workers", type=int, default=300, help="동시 실행 스레드 수 (기본 300)")
    args = parser.parse_args()

    total = args.total or (20 if args.smoke else 20000)
    workers = args.workers

    print(f"시작: 총 {total}건, 동시성 {workers} → {BASE_URL}/auth/register")

    start = time.time()
    results: list[str] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as executor:
        futures = [executor.submit(register_one, i) for i in range(total)]
        for i, future in enumerate(concurrent.futures.as_completed(futures), start=1):
            results.append(future.result())
            if i % 1000 == 0:
                print(f"  진행: {i}/{total}")
    elapsed = time.time() - start

    counts = Counter(results)
    print("\n=== 결과 요약 ===")
    print(f"총 소요 시간: {elapsed:.2f}초")
    print(f"처리량(TPS): {total / elapsed:.1f} req/s")
    for key, count in counts.most_common():
        print(f"  {key}: {count}건")


if __name__ == "__main__":
    main()
