# 개발 기록 스크립트

마일스톤(M1~M7)마다 소스 파일을 생성·수정할 때 사용한 스크립트를 기록용으로 보관한다.
저장소 루트에 흩어져 있던 것을 이 폴더로 옮겼다.

> ⚠️ 실행하지 말 것. 각 스크립트는 해당 시점의 코드로 파일을 **덮어쓰기** 때문에,
> 지금 실행하면 이후 마일스톤에서 개선한 코드가 사라진다.

| 스크립트 | 마일스톤 | 내용 |
| --- | --- | --- |
| `yamyam_setup.sh` | M1 | 실행되는 스타터 서버 |
| `yamyam_m2.sh` | M2 | 실제 데이터 적재 + 추천 로직 |
| `add_dataprep.sh` | M2 | 분석 노트북 → CSV 추출 스크립트(`data-prep/`) 추가 |
| `yamyam_m5.sh`, `yamyam_m5b.sh`, `fix_weather.sh` | M5 | 실시간 날씨 API 연동 + Caffeine 캐싱 |
| `yamyam_m7.sh`, `yamyam_m7b.sh`, `fix_m7_test.sh` | M7 | 선착순 쿠폰 동시성 제어 + 테스트 |
| `update_readme.sh`, `update_readme2.sh` | - | README 갱신 |
